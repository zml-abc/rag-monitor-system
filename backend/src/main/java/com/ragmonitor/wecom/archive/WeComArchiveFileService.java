package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragmonitor.config.WeComArchiveSettings;
import com.ragmonitor.wecom.WeComGateway;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.DependsOn;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 群文件自动处理：
 * 发现目标群（按群名）里的 file 消息 -> GetMediaData 下载校验 -> 调 backend-python 异步解析
 * -> 保存 task_id/missing -> 用现有智能机器人 aibot_send_msg 主动提示缺项。
 */
@Slf4j
@Service
@DependsOn("schemaMigrator")
public class WeComArchiveFileService {
    private static final String[] PARAM_KEYS = {
            "unit_kw", "project_code", "date", "dept", "use_dept", "manager", "user", "location"
    };
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WeComArchiveSettings settings;
    private final WeComArchiveClient archiveClient;
    private final WeComArchiveRepository archiveRepository;
    private final WeComArchiveFileRepository fileRepository;
    private final WeComArchiveFileSupplementRepository supplementRepository;
    private final WeComFormGenerationExceptionRepository generationExceptionRepository;
    private final WeComArchiveDirectory directory;
    private final WeComFormApiClient formApi;
    private final WeComGateway gateway;
    private final ObjectMapper json;
    private volatile LocalDateTime startedAt;
    private volatile LocalDateTime previousLastAliveAt;

    public WeComArchiveFileService(WeComArchiveSettings settings, WeComArchiveClient archiveClient,
                                   WeComArchiveRepository archiveRepository,
                                   WeComArchiveFileRepository fileRepository,
                                   WeComArchiveFileSupplementRepository supplementRepository,
                                   WeComFormGenerationExceptionRepository generationExceptionRepository,
                                   WeComArchiveDirectory directory,
                                   WeComFormApiClient formApi,
                                   WeComGateway gateway, ObjectMapper json) {
        this.settings = settings;
        this.archiveClient = archiveClient;
        this.archiveRepository = archiveRepository;
        this.fileRepository = fileRepository;
        this.supplementRepository = supplementRepository;
        this.generationExceptionRepository = generationExceptionRepository;
        this.directory = directory;
        this.formApi = formApi;
        this.gateway = gateway;
        this.json = json;
    }

    @PostConstruct
    public void logStartup() {
        if (!settings.fileParseEnabled()) {
            log.info("[wecom-archive-file] 群文件自动解析未启用");
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        previousLastAliveAt = archiveRepository.loadLastAliveAt();
        startedAt = now;
        archiveRepository.markStarted(startedAt);
        archiveRepository.touchAlive(now);
        int recovered = fileRepository.recoverInterrupted(now);
        log.info("[wecom-archive-file] 群文件自动解析已启用 目标群={} 表单后端={} 文件目录={} 缺项提示={} "
                        + "启动时间={} 上次存活={} 收回中断任务={}",
                settings.targetGroupNames().isEmpty() ? "未配置" : settings.targetGroupNames(),
                settings.formApiBaseUrl(), settings.fileDirPath(),
                settings.notifyEnabled() ? "开" : "关",
                startedAt.format(TIME),
                previousLastAliveAt == null ? "无（首次启动）" : previousLastAliveAt.format(TIME),
                recovered);
    }

    @Scheduled(fixedDelayString = "${app.wecom.archive.file-poll-interval-ms:3000}",
            initialDelayString = "${app.wecom.archive.file-initial-delay-ms:5000}")
    public synchronized void tick() {
        if (!settings.fileParseEnabled() || !settings.configured()) return;
        archiveRepository.touchAlive(LocalDateTime.now());
        try {
            discover();
        } catch (Exception e) {
            log.warn("[wecom-archive-file] 发现文件消息失败：{}", e.getMessage());
        }
        try {
            processPending();
        } catch (Exception e) {
            log.warn("[wecom-archive-file] 处理待下载任务失败：{}", e.getMessage());
        }
        try {
            pollParsing();
        } catch (Exception e) {
            log.warn("[wecom-archive-file] 轮询解析任务失败：{}", e.getMessage());
        }
        try {
            processSupplements();
        } catch (Exception e) {
            log.warn("[wecom-archive-file] 处理群内补充信息失败：{}", e.getMessage());
        }
        try {
            notifyReady();
        } catch (Exception e) {
            log.warn("[wecom-archive-file] 发送缺项提示失败：{}", e.getMessage());
        }
        try {
            notifyParseErrors();
        } catch (Exception e) {
            log.warn("[wecom-archive-file] 发送解析失败提示失败：{}", e.getMessage());
        }
    }

    /** 发现还没有任务的群文件消息；非目标群也落一条 ignored 记录，避免每轮重复查接口。 */
    private void discover() throws Exception {
        if (settings.targetGroupNames().isEmpty()) return;
        List<ArchiveMessage> candidates = archiveRepository.unprocessedFileMessages(30);
        for (ArchiveMessage m : candidates) {
            JsonNode raw = json.readTree(m.rawJson());
            JsonNode file = raw.path("file");
            String fileName = file.path("filename").asText("");
            if (fileName.isBlank()) fileName = m.msgId();
            String fileExt = file.path("fileext").asText("");
            long fileSize = file.path("filesize").asLong(0L);
            String md5 = file.path("md5sum").asText("");
            String sdkFileId = file.path("sdkfileid").asText("");
            LocalDateTime now = LocalDateTime.now();

            String groupName = directory.groupName(m.roomId());
            if (groupName.isBlank()) {
                if (directory.isUnsupportedGroup(m.roomId())) {
                    fileRepository.insert(m.msgId(), m.roomId(), "", m.senderId(), "",
                            fileName, fileExt, fileSize, md5, sdkFileId,
                            "ignored", "skipped", "非内部群，groupchat/get 不支持解析群名", m.msgTime(), now);
                }
                continue;
            }
            if (!settings.targetGroupNames().contains(groupName)) {
                fileRepository.insert(m.msgId(), m.roomId(), groupName, m.senderId(), "",
                        fileName, fileExt, fileSize, md5, sdkFileId,
                        "ignored", "skipped", "群不在目标群名列表", m.msgTime(), now);
                continue;
            }
            if (sdkFileId.isBlank()) {
                fileRepository.insert(m.msgId(), m.roomId(), groupName, m.senderId(), "",
                        fileName, fileExt, fileSize, md5, "",
                        "ignored", "skipped", "文件消息缺少 sdkfileid", m.msgTime(), now);
                continue;
            }
            String senderName = directory.displayUserName(m.senderId());
            ArchiveFileIntakePolicy.Decision decision = ArchiveFileIntakePolicy.decide(
                    m.msgTime(), startedAt, previousLastAliveAt, now);
            if (decision == ArchiveFileIntakePolicy.Decision.IGNORE) {
                fileRepository.insert(m.msgId(), m.roomId(), groupName, m.senderId(), senderName,
                        fileName, fileExt, fileSize, md5, sdkFileId,
                        "ignored", "skipped", "本次启动前的历史文件，不自动处理", m.msgTime(), now);
                continue;
            }
            if (decision == ArchiveFileIntakePolicy.Decision.HOLD) {
                int held = fileRepository.insert(m.msgId(), m.roomId(), groupName, m.senderId(), senderName,
                        fileName, fileExt, fileSize, md5, sdkFileId,
                        "held", "held", "停机期间收到，等待人工处理", m.msgTime(), now);
                if (held > 0) {
                    log.info("[wecom-archive-file] 停机期间文件待人工处理 msgId={} 群={} 发送人={} 文件={}",
                            m.msgId(), groupName, senderName, fileName);
                }
                continue;
            }
            int inserted = fileRepository.insert(m.msgId(), m.roomId(), groupName, m.senderId(), senderName,
                    fileName, fileExt, fileSize, md5, sdkFileId, "pending", "pending", "",
                    m.msgTime(), now);
            if (inserted > 0) {
                log.info("[wecom-archive-file] 发现群文件 msgId={} 群={} 发送人={} 文件={} 大小={}",
                        m.msgId(), groupName, senderName, fileName, fileSize);
            }
        }
    }

    private void processPending() {
        for (ArchiveFileTask task : fileRepository.findByStatus("pending", 2)) {
            // 新文件、停机文件点「处理」、失败重试都会经过这里，在下载前统一拦住非入固文件。
            if (ArchiveScopePolicy.isOutOfScopeName(task.fileName())) {
                if (fileRepository.markOutOfScope(task.id(), ArchiveScopePolicy.OUT_OF_SCOPE_REASON,
                        LocalDateTime.now()) > 0) {
                    generationExceptionRepository.resolve("archive-file-" + task.id());
                    log.info("[wecom-archive-file] 非入固文件不解析不回群 taskId={} 群={} 发送人={} 文件={}",
                            task.id(), task.groupName(), task.senderName(), task.fileName());
                }
                continue;
            }
            if (!fileRepository.claimPending(task.id(), LocalDateTime.now())) continue;
            downloadAndSubmit(task);
        }
    }

    private void downloadAndSubmit(ArchiveFileTask task) {
        Path temp = null;
        try {
            Path dir = settings.fileDirPath();
            Files.createDirectories(dir);
            String safeName = sanitizeFileName(task.fileName(), task.fileExt());
            Path finalPath = dir.resolve(task.id() + "_" + safeName).normalize();
            if (!finalPath.startsWith(dir)) {
                throw new IOException("非法文件路径");
            }
            temp = dir.resolve(finalPath.getFileName() + ".part");
            Files.deleteIfExists(temp);

            MessageDigest md5 = MessageDigest.getInstance("MD5");
            long total;
            try (OutputStream raw = Files.newOutputStream(temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                 DigestOutputStream out = new DigestOutputStream(raw, md5)) {
                total = archiveClient.downloadMedia(task.sdkFileId(), out);
            }
            if (task.fileSize() > 0 && total != task.fileSize()) {
                throw new IOException("文件大小校验失败 expected=" + task.fileSize() + " actual=" + total);
            }
            String gotMd5 = HexFormat.of().formatHex(md5.digest());
            if (!task.md5().isBlank() && !gotMd5.equalsIgnoreCase(task.md5())) {
                throw new IOException("文件 MD5 校验失败");
            }
            Files.move(temp, finalPath, StandardCopyOption.REPLACE_EXISTING);
            temp = null;

            fileRepository.markUploading(task.id(), finalPath.toString(), LocalDateTime.now());
            WeComFormApiClient.UploadResult uploaded = formApi.upload(finalPath, safeName);
            String jobId = formApi.startParse(uploaded.path());
            fileRepository.markParsing(task.id(), "", jobId, finalPath.toString(), LocalDateTime.now());
            log.info("[wecom-archive-file] 已提交自动表单解析 taskId={} 群={} 发送人={} 文件={} 大小={} jobId={}",
                    task.id(), task.groupName(), task.senderName(), task.fileName(), total, jobId);
        } catch (Exception e) {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 清理临时文件失败不影响任务错误状态
                }
            }
            String error = truncate(describe(e), 900);
            fileRepository.markParseError(task.id(), error, LocalDateTime.now());
            log.warn("[wecom-archive-file] 下载/上传失败 taskId={} 文件={}：{}",
                    task.id(), task.fileName(), error);
        }
    }

    private void pollParsing() {
        for (ArchiveFileTask task : fileRepository.findByStatus("parsing", 10)) {
            if (task.parseJobId().isBlank()) {
                fileRepository.markParseError(task.id(), "缺少 parse_job_id", LocalDateTime.now());
                continue;
            }
            try {
                JsonNode job = formApi.jobStatus(task.parseJobId());
                String status = job.path("status").asText("");
                if ("running".equals(status)) {
                    fileRepository.updateProgress(task.id(), job.path("percent").asInt(0),
                            job.path("stage").asText(""), LocalDateTime.now());
                } else if ("error".equals(status)) {
                    String error = job.path("error").asText("解析失败");
                    fileRepository.markParseError(task.id(), error, LocalDateTime.now());
                    String exceptionReason = (isArchiveLimitError(error) || isNestedArchiveError(error))
                            ? error : "文件解析失败：" + error;
                    generationExceptionRepository.report(
                            "archive-file-" + task.id(), taskDisplayName(task),
                            "archive", task.id(), exceptionReason);
                    log.warn("[wecom-archive-file] 解析失败 taskId={} 文件={}：{}", task.id(), task.fileName(), error);
                } else if ("done".equals(status)) {
                    JsonNode result = job.path("result");
                    String formTaskId = result.path("task_id").asText("");
                    JsonNode missing = result.path("missing");
                    String missingJson = missing.isArray() ? missing.toString() : "[]";
                    String missingText = result.path("missing_text").asText("");
                    int itemCount = result.path("total_items").asInt(0);
                    List<String> projectMissing = ArchiveMissingFields.projectMissing(missing);
                    boolean noItems = itemCount <= 0;
                    List<ArchiveMissingFields.FileMissing> fileMissing =
                            ArchiveMissingFields.fileMissing(json, result.toString());
                    boolean allFilesComplete = !fileMissing.isEmpty()
                            && fileMissing.stream().allMatch(f -> f.missing().isEmpty());
                    boolean hasReadyFile = fileMissing.stream().anyMatch(f -> f.missing().isEmpty());
                    String notifyStatus = noItems ? "pending"
                            : ((projectMissing.isEmpty() || allFilesComplete) ? "skipped" : "pending");
                    fileRepository.markParsed(task.id(), formTaskId, itemCount, missingJson, missingText,
                            result.toString(), notifyStatus, LocalDateTime.now());
                    generationExceptionRepository.resolve("archive-file-" + task.id());
                    if (!formTaskId.isBlank()) {
                        try {
                            formApi.renameTask(formTaskId, task.groupName() + "-" + stripExt(task.fileName()));
                        } catch (Exception e) {
                            log.debug("[wecom-archive-file] 重命名自动表单任务失败 taskId={}：{}", task.id(), e.getMessage());
                        }
                    }
                    log.info("[wecom-archive-file] 解析完成 taskId={} 文件={} 物品数={} 项目参数缺项={} 表单任务={}",
                            task.id(), task.fileName(), itemCount, projectMissing, formTaskId);
                    String partialFailure = partialFileFailureReason(result);
                    String exceptionId = formTaskId.isBlank() ? "archive-file-" + task.id() : formTaskId;
                    if (noItems) {
                        String reason = parseFailureReason(result);
                        generationExceptionRepository.report(exceptionId, taskDisplayName(task),
                                "archive", task.id(), "文件解析失败：" + reason);
                        log.warn("[wecom-archive-file] 解析未识别到可入库物品 taskId={} 文件={}：{}",
                                task.id(), task.fileName(), truncate(reason, 500));
                    } else {
                        if (!partialFailure.isBlank()) {
                            generationExceptionRepository.report(exceptionId, taskDisplayName(task),
                                    "archive", task.id(), "文件解析失败：" + partialFailure);
                            log.warn("[wecom-archive-file] 部分文件解析失败 taskId={} 文件={}：{}",
                                    task.id(), task.fileName(), truncate(partialFailure, 500));
                        }
                        if ((projectMissing.isEmpty() || allFilesComplete) && !formTaskId.isBlank()) {
                            try {
                                autoGenerate(task, formTaskId, missingJson, result);
                            } catch (Exception e) {
                                String reason = generationReason(e);
                                ObjectNode failed = resultObject(result.toString());
                                failed.put("generationError", truncate(reason, 900));
                                failed.put("generationFailedAt", LocalDateTime.now().format(TIME));
                                fileRepository.updateAfterSupplement(task.id(), missingJson,
                                        failed.toString(), LocalDateTime.now());
                                generationExceptionRepository.report(formTaskId, taskDisplayName(task),
                                        "archive", task.id(), reason);
                                log.warn("[wecom-archive-file] 无缺项文件自动生成失败 taskId={}：{}", task.id(),
                                        truncate(reason, 500));
                            }
                        } else if (hasReadyFile && !formTaskId.isBlank()) {
                            try {
                                autoGenerateReadyFiles(task, formTaskId, missingJson, result);
                            } catch (Exception e) {
                                log.warn("[wecom-archive-file] 多文件先生成可生成文件失败 taskId={}：{}",
                                        task.id(), truncate(describe(e), 500));
                            }
                        }
                    }
                }
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().value() == 404) {
                    String error = "解析任务不存在或已过期";
                    fileRepository.markParseError(task.id(), error, LocalDateTime.now());
                    generationExceptionRepository.report(
                            "archive-file-" + task.id(), taskDisplayName(task),
                            "archive", task.id(), "文件解析失败：" + error);
                } else {
                    log.warn("[wecom-archive-file] 轮询解析状态失败 taskId={} HTTP {}",
                            task.id(), e.getStatusCode().value());
                }
            } catch (Exception e) {
                log.warn("[wecom-archive-file] 轮询解析状态异常 taskId={}：{}", task.id(), e.getMessage());
            }
        }
    }

    /**
     * 扫描群内「补充：字段=内容」的回复，匹配同一群同一发送人的待补全文件任务。
     * 识别成功后把参数写回自动表单任务并触发生成，最后在群里回复“收到，辛苦了”。
     */
    private void processSupplements() {
        for (ArchiveMessage message : archiveRepository.unprocessedSupplementMessages(30)) {
            String content = "";
            Long taskId = null;
            String parsedJson = "";
            try {
                JsonNode raw = json.readTree(message.rawJson());
                content = raw.path("text").path("content").asText("");
                String groupName = directory.groupName(message.roomId());
                if (groupName.isBlank() || !settings.targetGroupNames().contains(groupName)) {
                    recordSupplement(message, null, content, "", "ignored", "群不在目标群名列表");
                    continue;
                }
                if (ArchiveFileIntakePolicy.shouldIgnoreSupplement(message.msgTime(), startedAt)) {
                    recordSupplement(message, null, content, "", "ignored", "本次启动前的补充消息，不自动回复");
                    continue;
                }

                List<ArchiveFileTask> candidates = new ArrayList<>();
                for (ArchiveFileTask candidate : fileRepository.findPendingBySender(
                        message.roomId(), message.senderId(), 30)) {
                    List<String> candidateMissing = ArchiveMissingFields.projectMissing(json,
                            candidate.missingJson());
                    if (candidateMissing.isEmpty() || candidate.formTaskId() == null
                            || candidate.formTaskId().isBlank()) continue;
                    if (message.msgTime() != null && candidate.createdAt() != null
                            && message.msgTime().isBefore(candidate.createdAt().minusSeconds(5))) continue;
                    candidates.add(candidate);
                }
                if (candidates.isEmpty()) {
                    recordSupplement(message, null, content, "", "no_task",
                            "没有匹配到该发送人的待补全群文件任务");
                    continue;
                }

                ArchiveFileTask latest = candidates.get(0);
                List<String> latestMissing = ArchiveMissingFields.projectMissing(json, latest.missingJson());
                boolean multiFileReply = ArchiveSupplementParser.hasFileSections(content);
                ArchiveSupplementParser.MultiResult multiParsed = multiFileReply
                        ? ArchiveSupplementParser.parseMultiFile(content) : null;
                ArchiveSupplementParser.Result parsed = multiFileReply
                        ? null : ArchiveSupplementParser.parse(content, latestMissing);
                Map<String, String> suppliedFields = multiFileReply
                        ? multiParsed.flattenedFields() : parsed.fields();
                ArchiveFileTask target = pickSupplementTarget(candidates, suppliedFields, quotedPart(content));
                taskId = target.id();
                List<String> missing = ArchiveMissingFields.projectMissing(json, target.missingJson());
                parsedJson = json.writeValueAsString(suppliedFields);
                if (suppliedFields.isEmpty()) {
                    String hint = mentionPrefix(target) + "没有识别到可用的补充内容。\n"
                            + formatErrors(multiFileReply ? multiParsed.errors() : parsed.errors())
                            + (multiFileReply
                            ? ArchiveMissingFields.formatMultiPrompt(
                                    ArchiveMissingFields.fileMissing(json, target.resultJson()),
                                    unitNameFromTask(formApi.getTask(target.formTaskId())))
                            : ArchiveMissingFields.formatReplyInstruction(missing));
                    sendReply(target, hint);
                    recordSupplement(message, taskId, content, parsedJson, "invalid", hint);
                    continue;
                }

                JsonNode taskDetail = formApi.getTask(target.formTaskId());
                if (multiFileReply) {
                    handleMultiFileSupplement(target, message, content, parsedJson, multiParsed,
                            taskDetail, candidates);
                    continue;
                }
                Map<String, String> merged = paramsFromTask(taskDetail.path("params"));
                merged.putAll(parsed.fields());
                formApi.saveParams(target.formTaskId(), merged);

                JsonNode project = taskDetail.path("project");
                if (!project.isObject()) {
                    try {
                        project = json.readTree(target.resultJson() == null ? "{}" : target.resultJson())
                                .path("project");
                    } catch (Exception ignored) {
                        project = json.createObjectNode();
                    }
                }
                List<String> remaining = projectMissingFromParams(merged, project);
                ObjectNode resultNode = resultObject(target.resultJson());
                resultNode.set("params", json.valueToTree(merged));
                resultNode.put("supplementedAt", LocalDateTime.now().format(TIME));

                if (remaining.isEmpty()) {
                    String path = taskDetail.path("path").asText("");
                    try {
                        JsonNode generated = formApi.generate(path, target.formTaskId(), merged);
                        resultNode.set("generatedForms", generatedForms(generated, LocalDateTime.now()));
                        resultNode.put("generatedAt", LocalDateTime.now().format(TIME));
                        resultNode.remove("generationError");
                        fileRepository.updateAfterSupplement(target.id(), "[]", resultNode.toString(),
                                LocalDateTime.now());
                        generationExceptionRepository.resolve(target.formTaskId());
                        dismissDuplicatePending(candidates, target, resultNode);
                        String reply = mentionPrefix(target) + "收到，辛苦了。";
                        sendReply(target, reply);
                        recordSupplement(message, taskId, content, parsedJson, "generated", reply);
                        log.info("[wecom-archive-file] 已识别补充并生成表单 taskId={} 发送人={} 字段={}",
                                target.id(), target.senderName(), parsed.fields().keySet());
                    } catch (Exception e) {
                        String error = generationReason(e);
                        resultNode.put("generationError", truncate(error, 900));
                        fileRepository.updateAfterSupplement(target.id(),
                                json.valueToTree(missing).toString(), resultNode.toString(), LocalDateTime.now());
                        generationExceptionRepository.report(target.formTaskId(), taskDisplayName(target),
                                "archive", target.id(), error);
                        String reply = mentionPrefix(target) + "收到，辛苦了。";
                        sendReply(target, reply);
                        recordSupplement(message, taskId, content, parsedJson, "error", reply);
                        log.warn("[wecom-archive-file] 补充后自动生成失败 taskId={}：{}", target.id(),
                                truncate(error, 500));
                    }
                } else {
                    fileRepository.updateAfterSupplement(target.id(), json.valueToTree(remaining).toString(),
                            resultNode.toString(), LocalDateTime.now());
                    String reply = mentionPrefix(target) + "收到，辛苦了。\n"
                            + formatErrors(parsed.errors())
                            + "补充内容已记录，还缺少以下信息：\n"
                            + numberedList(remaining)
                            + ArchiveMissingFields.formatReplyInstruction(remaining);
                    sendReply(target, reply);
                    recordSupplement(message, taskId, content, parsedJson, "partial", reply);
                    log.info("[wecom-archive-file] 已记录群内补充 taskId={} 仍缺={}",
                            target.id(), remaining);
                }
            } catch (Exception e) {
                String error = describe(e);
                log.warn("[wecom-archive-file] 处理群内补充信息失败 msgId={}：{}", message.msgId(),
                        truncate(error, 500));
                recordSupplement(message, taskId, content, parsedJson, "error", truncate(error, 4500));
            }
        }
    }

    /** 处理「文件1：字段=值；文件2：字段=值」这种多文件分别补参的回复。 */
    private void handleMultiFileSupplement(ArchiveFileTask target, ArchiveMessage message,
                                           String content, String parsedJson,
                                           ArchiveSupplementParser.MultiResult parsed,
                                           JsonNode taskDetail,
                                           List<ArchiveFileTask> candidates) {
        Map<String, Map<String, String>> fileParams = fileParamsFromTask(taskDetail.path("file_params"));
        List<ArchiveMissingFields.FileMissing> files =
                ArchiveMissingFields.fileMissing(json, taskDetail.toString());
        Map<Integer, ArchiveMissingFields.FileMissing> byIndex = new LinkedHashMap<>();
        for (ArchiveMissingFields.FileMissing file : files) byIndex.put(file.index(), file);
        List<String> errors = new ArrayList<>(parsed.errors());
        boolean applied = false;
        for (Map.Entry<Integer, Map<String, String>> entry : parsed.fileFields().entrySet()) {
            ArchiveMissingFields.FileMissing file = byIndex.get(entry.getKey());
            if (file == null) {
                errors.add("未找到文件" + entry.getKey());
                continue;
            }
            Map<String, String> values = fileParams.computeIfAbsent(file.name(),
                    key -> new LinkedHashMap<>());
            values.putAll(entry.getValue());
            applied = true;
        }
        String unitName = unitNameFromTask(taskDetail);
        if (!applied) {
            String hint = mentionPrefix(target) + "没有识别到可用的补充内容。\n"
                    + formatErrors(errors)
                    + ArchiveMissingFields.formatMultiPrompt(files, unitName);
            sendReply(target, hint);
            recordSupplement(message, target.id(), content, parsedJson, "invalid", hint);
            return;
        }

        Map<String, String> global = paramsFromTask(taskDetail.path("params"));
        formApi.saveParams(target.formTaskId(), global, fileParams);
        JsonNode refreshed = formApi.getTask(target.formTaskId());
        List<ArchiveMissingFields.FileMissing> remainingFiles =
                ArchiveMissingFields.fileMissing(json, refreshed.toString());
        Map<String, Map<String, String>> refreshedFileParams =
                fileParamsFromTask(refreshed.path("file_params"));
        ObjectNode resultNode = resultObject(target.resultJson());
        syncResultFromTask(resultNode, refreshed);
        resultNode.put("supplementedAt", LocalDateTime.now().format(TIME));
        String missingJson = refreshed.path("missing").isArray()
                ? refreshed.path("missing").toString() : "[]";

        ArrayNode forms;
        try {
            forms = generateReadyFiles(target, target.formTaskId(), refreshed, global,
                    refreshedFileParams, remainingFiles, resultNode);
        } catch (Exception e) {
            String error = generationReason(e);
            resultNode.put("generationError", truncate(error, 900));
            fileRepository.updateAfterSupplement(target.id(), missingJson, resultNode.toString(),
                    LocalDateTime.now());
            generationExceptionRepository.report(target.formTaskId(), taskDisplayName(target),
                    "archive", target.id(), error);
            String reply = mentionPrefix(target) + "收到，辛苦了。\n" + formatErrors(errors);
            sendReply(target, reply);
            recordSupplement(message, target.id(), content, parsedJson, "error", reply);
            log.warn("[wecom-archive-file] 多文件补充后自动生成失败 taskId={}：{}",
                    target.id(), truncate(error, 500));
            return;
        }
        resultNode.set("generatedForms", forms);
        if (forms.size() > 0) resultNode.put("generatedAt", LocalDateTime.now().format(TIME));
        resultNode.remove("generationError");

        List<ArchiveMissingFields.FileMissing> stillMissing = new ArrayList<>();
        for (ArchiveMissingFields.FileMissing file : remainingFiles) {
            if (!file.missing().isEmpty()) stillMissing.add(file);
        }
        fileRepository.updateAfterSupplement(target.id(), missingJson, resultNode.toString(),
                LocalDateTime.now());

        if (stillMissing.isEmpty()) {
            generationExceptionRepository.resolve(target.formTaskId());
            dismissDuplicatePending(candidates, target, resultNode);
            String reply = mentionPrefix(target) + "收到，辛苦了。\n" + formatErrors(errors);
            sendReply(target, reply);
            recordSupplement(message, target.id(), content, parsedJson, "generated", reply);
            log.info("[wecom-archive-file] 多文件补充完成并生成表单 taskId={} 表单数={}",
                    target.id(), forms.size());
        } else {
            String reply = mentionPrefix(target) + "收到，辛苦了。\n"
                    + formatErrors(errors)
                    + "补充内容已记录，还缺少以下信息：\n"
                    + ArchiveMissingFields.formatMultiPrompt(stillMissing, unitName);
            sendReply(target, reply);
            recordSupplement(message, target.id(), content, parsedJson, "partial", reply);
            log.info("[wecom-archive-file] 多文件补充部分完成 taskId={} 仍缺文件数={}",
                    target.id(), stillMissing.size());
        }
    }

    /** 无缺项文件解析完成后直接生成表单，不发送群提示。 */
    private void autoGenerate(ArchiveFileTask task, String formTaskId, String missingJson,
                              JsonNode parseResult) {
        JsonNode taskDetail = formApi.getTask(formTaskId);
        Map<String, String> params = paramsFromTask(taskDetail.path("params"));
        Map<String, Map<String, String>> fileParams = fileParamsFromTask(taskDetail.path("file_params"));
        List<ArchiveMissingFields.FileMissing> fileMissing =
                ArchiveMissingFields.fileMissing(json, taskDetail.toString());
        String path = taskDetail.path("path").asText("");
        if (path.isBlank()) path = parseResult.path("path").asText("");
        ObjectNode resultNode = resultObject(parseResult.toString());
        syncResultFromTask(resultNode, taskDetail);
        ArrayNode forms;
        int generatedCount = 0;
        if (!fileMissing.isEmpty()) {
            forms = generateReadyFiles(task, formTaskId, taskDetail, params, fileParams,
                    fileMissing, resultNode);
            generatedCount = forms.size();
        } else {
            JsonNode generated = formApi.generate(path, formTaskId, params, fileParams, null);
            forms = generatedForms(generated, LocalDateTime.now());
            generatedCount = generated.path("generated").size();
        }
        resultNode.set("generatedForms", forms);
        resultNode.put("generatedAt", LocalDateTime.now().format(TIME));
        fileRepository.updateAfterSupplement(task.id(), missingJson == null ? "[]" : missingJson,
                resultNode.toString(), LocalDateTime.now());
        generationExceptionRepository.resolve(formTaskId);
        log.info("[wecom-archive-file] 无缺项文件已自动生成表单 taskId={} 表单数={}",
                task.id(), generatedCount);
    }

    /** 多文件：只生成已经补齐参数的文件，其他文件继续等群内补充。 */
    private void autoGenerateReadyFiles(ArchiveFileTask task, String formTaskId, String missingJson,
                                        JsonNode parseResult) {
        JsonNode taskDetail = formApi.getTask(formTaskId);
        List<ArchiveMissingFields.FileMissing> fileMissing =
                ArchiveMissingFields.fileMissing(json, taskDetail.toString());
        boolean hasReady = fileMissing.stream().anyMatch(f -> f.missing().isEmpty());
        if (!hasReady) return;
        Map<String, String> params = paramsFromTask(taskDetail.path("params"));
        Map<String, Map<String, String>> fileParams = fileParamsFromTask(taskDetail.path("file_params"));
        ObjectNode resultNode = resultObject(parseResult.toString());
        syncResultFromTask(resultNode, taskDetail);
        ArrayNode forms = generateReadyFiles(task, formTaskId, taskDetail, params, fileParams,
                fileMissing, resultNode);
        resultNode.set("generatedForms", forms);
        resultNode.put("generatedAt", LocalDateTime.now().format(TIME));
        fileRepository.updateAfterSupplement(task.id(), missingJson == null ? "[]" : missingJson,
                resultNode.toString(), LocalDateTime.now());
        generationExceptionRepository.resolve(formTaskId);
        log.info("[wecom-archive-file] 多文件已先生成可生成的文件 taskId={} 表单数={}",
                task.id(), forms.size());
    }

    /**
     * 按文件分别调用自动表单生成接口。已有对应文件的生成结果就保留，避免重复生成；
     * 返回的是合并后的 generatedForms（含 source / fileLabel 方便前端区分）。
     */
    private ArrayNode generateReadyFiles(ArchiveFileTask task, String formTaskId, JsonNode taskDetail,
                                         Map<String, String> params,
                                         Map<String, Map<String, String>> fileParams,
                                         List<ArchiveMissingFields.FileMissing> fileMissing,
                                         ObjectNode resultNode) {
        ArrayNode out = json.createArrayNode();
        JsonNode existingNode = resultNode.path("generatedForms");
        boolean hasReady = fileMissing.stream().anyMatch(f -> f.missing().isEmpty());
        if (!hasReady) {
            if (existingNode.isArray()) {
                for (JsonNode item : existingNode) out.add(item.deepCopy());
            }
            return out;
        }
        Set<String> pendingNames = new HashSet<>();
        for (ArchiveMissingFields.FileMissing file : fileMissing) {
            if (!file.missing().isEmpty()) pendingNames.add(file.name());
        }
        Set<String> haveSources = new HashSet<>();
        if (existingNode.isArray()) {
            for (JsonNode item : existingNode) {
                String source = item.path("source").asText("");
                if (source.isBlank() || pendingNames.contains(source)) continue;
                out.add(item.deepCopy());
                haveSources.add(source);
            }
        }
        String path = taskDetail.path("path").asText("");
        for (ArchiveMissingFields.FileMissing file : fileMissing) {
            if (!file.missing().isEmpty() || haveSources.contains(file.name())) continue;
            try {
                JsonNode generated = formApi.generate(path, formTaskId, params, fileParams,
                        file.name());
                appendGeneratedForms(out, generated, LocalDateTime.now());
            } catch (Exception e) {
                throw new IllegalStateException("文件" + file.label() + "自动生成失败："
                        + generationReason(e));
            }
        }
        return out;
    }

    private ArrayNode generatedForms(JsonNode generated, LocalDateTime now) {
        ArrayNode out = json.createArrayNode();
        appendGeneratedForms(out, generated, now);
        return out;
    }

    private void appendGeneratedForms(ArrayNode out, JsonNode generated, LocalDateTime now) {
        for (JsonNode job : generated.path("generated")) {
            ObjectNode item = json.createObjectNode();
            item.put("id", job.path("id").asText(""));
            item.put("name", job.path("name").asText(""));
            item.put("templateId", job.path("template_id").asText(""));
            item.put("templateName", job.path("template_name").asText(""));
            item.put("rows", job.path("rows").asInt(0));
            if (job.has("validation")) item.set("validation", job.get("validation"));
            if (job.has("source") && !job.path("source").isNull()) {
                item.put("source", job.path("source").asText(""));
            }
            if (job.has("file_label")) item.put("fileLabel", job.path("file_label").asText(""));
            item.put("generatedAt", now.format(TIME));
            out.add(item);
        }
    }

    private void dismissDuplicatePending(List<ArchiveFileTask> candidates, ArchiveFileTask target,
                                         ObjectNode generatedResult) {
        if (target.md5() == null || target.md5().isBlank()) return;
        for (ArchiveFileTask other : candidates) {
            if (other.id().equals(target.id())) continue;
            if (other.md5() != null && other.md5().equalsIgnoreCase(target.md5())) {
                ObjectNode copy = resultObject(other.resultJson());
                copy.put("duplicateOfGeneratedTask", target.id());
                fileRepository.updateAfterSupplement(other.id(), "[]", copy.toString(), LocalDateTime.now());
            }
        }
    }

    private Map<String, String> paramsFromTask(JsonNode paramsNode) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : PARAM_KEYS) {
            out.put(key, paramsNode == null ? "" : paramsNode.path(key).asText("").trim());
        }
        return out;
    }

    private Map<String, Map<String, String>> fileParamsFromTask(JsonNode fileParamsNode) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        if (fileParamsNode == null || !fileParamsNode.isObject()) return out;
        java.util.Iterator<Map.Entry<String, JsonNode>> fields = fileParamsNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            Map<String, String> values = new LinkedHashMap<>();
            for (String key : PARAM_KEYS) {
                String value = entry.getValue().path(key).asText("").trim();
                if (!value.isBlank()) values.put(key, value);
            }
            if (!values.isEmpty()) out.put(entry.getKey(), values);
        }
        return out;
    }

    private static String unitNameFromTask(JsonNode taskDetail) {
        return taskDetail == null ? "" : taskDetail.path("params").path("unit_kw").asText("");
    }

    private void syncResultFromTask(ObjectNode resultNode, JsonNode taskDetail) {
        if (taskDetail == null || !taskDetail.isObject()) return;
        for (String key : List.of("params", "file_params", "file_missing", "file_values",
                "files", "missing", "missing_text", "param_issues", "param_candidates")) {
            if (taskDetail.has(key)) resultNode.set(key, taskDetail.get(key));
        }
    }

    /** 与 backend-python pipeline.prepare_card 里的 project_missing 顺序和优先级一致。 */
    private static List<String> projectMissingFromParams(Map<String, String> params, JsonNode project) {
        List<String> missing = new ArrayList<>();
        String date = firstNonBlank(params.get("date"), project.path("date").asText(""));
        if (date.isBlank()) missing.add("取得/验收日期");
        String dept = firstNonBlank(params.get("dept"), project.path("mgmt_dept").asText(""));
        if (dept.isBlank()) missing.add("管理部门");
        String manager = firstNonBlank(params.get("manager"), project.path("manager").asText(""));
        if (manager.isBlank()) missing.add("管理人");
        String projectCode = firstNonBlank(params.get("project_code"), project.path("project_code").asText(""));
        if (projectCode.isBlank()) missing.add("项目代码");
        String location = firstNonBlank(params.get("location"), project.path("location").asText(""));
        if (location.isBlank()) missing.add("存放地点");
        return missing;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return "";
    }

    private static String numberedList(List<String> fields) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            sb.append(i + 1).append(". ").append(fields.get(i)).append("\n");
        }
        return sb.toString();
    }

    private static String formatErrors(List<String> errors) {
        if (errors == null || errors.isEmpty()) return "";
        return "提示：" + String.join("；", errors) + "\n";
    }

    /** 同一发送人有多个待补全文件时，优先按引用消息和补充字段覆盖率匹配对应任务。 */
    private ArchiveFileTask pickSupplementTarget(List<ArchiveFileTask> candidates,
                                                   Map<String, String> fields, String quotePart) {
        ArchiveFileTask best = candidates.get(0);
        int bestScore = -1;
        for (ArchiveFileTask candidate : candidates) {
            List<String> labels = ArchiveMissingFields.projectMissing(json, candidate.missingJson());
            Set<String> missingKeys = new HashSet<>();
            int quoteMatches = 0;
            for (String label : labels) {
                String key = ArchiveSupplementParser.paramKeyForLabel(label);
                if (key != null) missingKeys.add(key);
                if (quotePart != null && !quotePart.isBlank() && quotePart.contains(label)) quoteMatches++;
            }
            int covered = 0;
            for (String key : missingKeys) if (fields.containsKey(key)) covered++;
            boolean complete = !missingKeys.isEmpty() && covered >= missingKeys.size();
            boolean coversAll = complete && fields.keySet().containsAll(missingKeys);
            int score = quoteMatches * 100 + (complete ? 40 : 0) + (coversAll ? 60 : 0) + covered * 10;
            if (score > bestScore || (score == bestScore && candidate.id() > best.id())) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    /** 企业微信引用/回复消息的文本里，引用原文在 “------” 分隔线之前。 */
    private static String quotedPart(String content) {
        if (content == null) return "";
        String text = content.replace("\r\n", "\n");
        if (!text.startsWith("这是一条引用/回复消息：") && !text.startsWith("This is a quote/reply:")) {
            return "";
        }
        int index = text.indexOf("\n------\n");
        if (index < 0) index = text.indexOf("\n------");
        return index < 0 ? text : text.substring(0, index);
    }

    private ObjectNode resultObject(String resultJson) {
        try {
            JsonNode node = json.readTree(resultJson == null || resultJson.isBlank() ? "{}" : resultJson);
            if (node instanceof ObjectNode object) return object;
        } catch (Exception ignored) {
            // 历史 result_json 非法时用空对象兜底
        }
        return json.createObjectNode();
    }

    private void recordSupplement(ArchiveMessage message, Long taskId, String content, String parsedJson,
                                  String status, String resultText) {
        supplementRepository.save(new WeComArchiveFileSupplementRepository.WeComArchiveFileSupplement(
                message.msgId(), taskId, message.roomId(), message.senderId(),
                truncate(content, 20000), truncate(parsedJson, 20000), status,
                truncate(resultText, 5000), message.msgTime()));
    }

    private boolean sendReply(ArchiveFileTask task, String text) {
        try {
            Integer code = gateway.sendProactiveMarkdown(task.roomId(), text).get(12, TimeUnit.SECONDS);
            if (code != null && code == 0) return true;
            log.warn("[wecom-archive-file] 群内补充回复发送失败 taskId={} errcode={}", task.id(), code);
        } catch (Exception e) {
            log.warn("[wecom-archive-file] 群内补充回复异常 taskId={}：{}", task.id(),
                    truncate(describe(e), 500));
        }
        return false;
    }

    public List<ArchiveFileTask> heldFiles(int limit) {
        return fileRepository.findHeld(limit);
    }

    public int heldCount() {
        return fileRepository.countHeld();
    }

    public boolean processHeld(long id) {
        int updated = fileRepository.releaseHeld(id, LocalDateTime.now());
        if (updated > 0) tick();
        return updated > 0;
    }

    public boolean dismissHeld(long id) {
        return fileRepository.ignoreHeld(id, LocalDateTime.now()) > 0;
    }

    private void notifyReady() {
        if (!settings.notifyEnabled()) return;
        for (ArchiveFileTask task : fileRepository.findNotifyReady(5)) {
            // 启动后的新文件和人工点「处理」的停机文件都要回群；同一文件再次发送也回复。
            String text = buildNotifyText(task);
            if (text.isBlank()) {
                fileRepository.markNotify(task.id(), "skipped", "", "", LocalDateTime.now());
                continue;
            }
            try {
                Integer code = gateway.sendProactiveMarkdown(task.roomId(), text).get(12, TimeUnit.SECONDS);
                if (code != null && code == 0) {
                    fileRepository.markNotify(task.id(), "sent", "", text, LocalDateTime.now());
                    log.info("[wecom-archive-file] 缺项提示已发送 taskId={} 群={} 文件={}",
                            task.id(), task.groupName(), task.fileName());
                } else {
                    String error = code == null ? "主动推送无响应"
                            : code == -2 ? "机器人长连接未就绪" : "企业微信返回 errcode=" + code;
                    fileRepository.markNotify(task.id(), "error", error, text, LocalDateTime.now());
                    log.warn("[wecom-archive-file] 缺项提示发送失败 taskId={}：{}", task.id(), error);
                }
            } catch (Exception e) {
                String error = truncate(describe(e), 900);
                fileRepository.markNotify(task.id(), "error", error, text, LocalDateTime.now());
                log.warn("[wecom-archive-file] 缺项提示发送异常 taskId={}：{}", task.id(), error);
            }
        }
    }

    /** 解析后没有识别到物品时，也在群里给出原因，避免用户觉得机器人没有回应。 */
    private void notifyParseErrors() {
        if (!settings.notifyEnabled()) return;
        for (ArchiveFileTask task : fileRepository.findParseErrorNotifyReady(5)) {
            String text = buildParseErrorNotifyText(task);
            try {
                Integer code = gateway.sendProactiveMarkdown(task.roomId(), text).get(12, TimeUnit.SECONDS);
                if (code != null && code == 0) {
                    fileRepository.markNotify(task.id(), "sent", "", text, LocalDateTime.now());
                    log.info("[wecom-archive-file] 解析失败提示已发送 taskId={} 群={} 文件={}",
                            task.id(), task.groupName(), task.fileName());
                } else {
                    String error = code == null ? "主动推送无响应"
                            : code == -2 ? "机器人长连接未就绪" : "企业微信返回 errcode=" + code;
                    fileRepository.markNotify(task.id(), "error", error, text, LocalDateTime.now());
                    log.warn("[wecom-archive-file] 解析失败提示发送失败 taskId={}：{}", task.id(), error);
                }
            } catch (Exception e) {
                String error = truncate(describe(e), 900);
                fileRepository.markNotify(task.id(), "error", error, text, LocalDateTime.now());
                log.warn("[wecom-archive-file] 解析失败提示发送异常 taskId={}：{}", task.id(), error);
            }
        }
    }

    private String buildParseErrorNotifyText(ArchiveFileTask task) {
        if (isNestedArchiveError(task.parseError())) {
            return mentionPrefix(task) + task.parseError();
        }
        return mentionPrefix(task) + "收到，辛苦了。";
    }

    /** 压缩包里部分文件识别失败时，列出这些文件和原因；全部成功时返回空字符串。 */
    static String partialFileFailureReason(JsonNode result) {
        if (result == null) return "";
        JsonNode files = result.path("files");
        if (!files.isArray() || files.size() < 2) return "";
        List<String> failed = new ArrayList<>();
        int recognized = 0;
        for (JsonNode file : files) {
            String status = file.path("status").asText("");
            int rows = file.path("rows_count").asInt(0);
            if ("ok".equalsIgnoreCase(status) && rows > 0) {
                recognized++;
                continue;
            }
            if (!"error".equalsIgnoreCase(status) && !"no_items".equalsIgnoreCase(status)) continue;
            String name = file.path("name").asText("").trim();
            String reason = file.path("reason").asText("").trim();
            if (name.isBlank() && reason.isBlank()) continue;
            failed.add((name.isBlank() ? "未命名文件" : name) + (reason.isBlank() ? "" : "：" + reason));
        }
        if (recognized <= 0 || failed.isEmpty()) return "";
        return String.join("；", failed);
    }

    private static String parseFailureReason(JsonNode result) {
        if (result == null) return "未识别到可入库的物品";
        JsonNode files = result.path("files");
        if (files.isArray()) {
            List<String> failed = new ArrayList<>();
            for (JsonNode file : files) {
                String status = file.path("status").asText("");
                if (!"error".equalsIgnoreCase(status) && !"no_items".equalsIgnoreCase(status)) continue;
                String name = file.path("name").asText("").trim();
                String reason = file.path("reason").asText("").trim();
                if (name.isBlank() && reason.isBlank()) continue;
                failed.add((name.isBlank() ? "未命名文件" : name) + (reason.isBlank() ? "" : "：" + reason));
            }
            if (!failed.isEmpty()) return String.join("；", failed);
        }
        JsonNode warnings = result.path("warnings");
        if (warnings.isArray() && warnings.size() > 0) {
            String warning = warnings.get(0).asText("").trim();
            if (!warning.isBlank()) return warning;
        }
        return "未识别到可入库的物品";
    }

    private String buildNotifyText(ArchiveFileTask task) {
        // 群内只提示“项目参数”缺项（单位关键字/项目代码/取得验收日期/管理部门/管理人/存放地点），
        // 不把“原值缺失（31 项：书名…）”这类行级数据问题发到群里。
        List<String> missing = ArchiveMissingFields.projectMissing(json, task.missingJson());
        if (missing.isEmpty()) return "";
        String unitName = "";
        try {
            if (task.resultJson() != null && !task.resultJson().isBlank()) {
                JsonNode result = json.readTree(task.resultJson());
                unitName = result.path("params").path("unit_kw").asText("");
            }
        } catch (Exception ignored) {
            // 单位参数读取失败不影响缺项提示
        }
        List<ArchiveMissingFields.FileMissing> fileMissing =
                ArchiveMissingFields.fileMissing(json, task.resultJson());
        if (fileMissing.size() > 1) {
            String multiText = ArchiveMissingFields.formatMultiPrompt(fileMissing, unitName);
            if (!multiText.isBlank()) return mentionPrefix(task) + multiText;
        }
        return mentionPrefix(task) + ArchiveMissingFields.formatPrompt(missing, unitName);
    }

    /**
     * 企业微信 markdown 的 @成员语法是 {@code <@userid>}。
     * 外部联系人 userid（wm/wo 开头）不一定支持这个语法，退化为纯文本 @姓名。
     */
    private String mentionPrefix(ArchiveFileTask task) {
        // 智能机器人 aibot_send_msg 的 markdown 不解析 <@userid>/<@open_userid>，
        // 会原样显示尖括号，所以这里使用普通文本 @姓名。
        String name = task.senderName() == null ? "" : task.senderName().trim();
        return name.isBlank() ? "" : "@" + name + " ";
    }

    private static String sanitizeFileName(String name, String ext) {
        String base = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (base.isBlank()) base = "file";
        if (ext != null && !ext.isBlank() && !base.toLowerCase().endsWith("." + ext.toLowerCase())) {
            base = base + "." + ext;
        }
        if (base.length() > 140) {
            int dot = base.lastIndexOf('.');
            String suffix = dot >= 0 && base.length() - dot <= 16 ? base.substring(dot) : "";
            base = base.substring(0, Math.max(1, 140 - suffix.length())) + suffix;
        }
        return base;
    }

    private static String stripExt(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private String generationReason(Exception e) {
        if (e instanceof RestClientResponseException re) {
            String body = re.getResponseBodyAsString();
            try {
                JsonNode node = json.readTree(body);
                String detail = node.path("detail").asText("");
                if (!detail.isBlank()) return detail;
            } catch (Exception ignored) {
                // 非 JSON 错误响应直接保留下面的 HTTP 摘要
            }
            return "自动表单接口 " + re.getStatusCode().value() + "：" + truncate(body, 500);
        }
        return describe(e);
    }

    static boolean isArchiveLimitError(String error) {
        if (error == null || error.isBlank()) return false;
        return error.contains("上限") && (error.contains("文件过多") || error.contains("过大"));
    }

    static boolean isNestedArchiveError(String error) {
        return error != null && error.contains("其他压缩包") && error.contains("重新打包成一个压缩包");
    }

    private static String taskDisplayName(ArchiveFileTask task) {
        String group = task.groupName() == null ? "" : task.groupName().trim();
        String file = stripExt(task.fileName() == null ? "" : task.fileName());
        return (group.isBlank() ? "" : group + "-") + file;
    }

    private static String describe(Exception e) {
        if (e instanceof RestClientResponseException re) {
            return "自动表单接口 " + re.getStatusCode().value() + "：" + truncate(re.getResponseBodyAsString(), 500);
        }
        String message = e.getMessage();
        return e.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
