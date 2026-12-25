package com.ragmonitor.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.wecom.archive.ArchiveMissingFields;
import com.ragmonitor.wecom.archive.ArchiveMessage;
import com.ragmonitor.wecom.archive.ArchiveFileTask;
import com.ragmonitor.wecom.archive.WeComArchiveDirectory;
import com.ragmonitor.wecom.archive.WeComArchiveFileRepository;
import com.ragmonitor.wecom.archive.WeComArchiveFileService;
import com.ragmonitor.wecom.archive.WeComArchiveRepository;
import com.ragmonitor.wecom.archive.WeComArchiveSyncService;
import com.ragmonitor.wecom.archive.WeComFormApiClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 会话存档本地开发/运维接口。
 *
 * <p>{@code GET /api/wecom/archive/status} 看游标、条数、最近错误；
 * {@code POST /api/wecom/archive/pull} 手工触发一次拉取；
 * {@code GET /api/wecom/archive/messages} 查看已入库的消息（最新在前）。</p>
 */
@RestController
@RequestMapping("/api/wecom/archive")
public class WeComArchiveController {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WeComArchiveSyncService syncService;
    private final WeComArchiveRepository repository;
    private final WeComArchiveFileRepository fileRepository;
    private final WeComArchiveFileService fileService;
    private final WeComArchiveDirectory directory;
    private final WeComFormApiClient formApi;
    private final ObjectMapper json;

    public WeComArchiveController(WeComArchiveSyncService syncService, WeComArchiveRepository repository,
                                  WeComArchiveFileRepository fileRepository, WeComArchiveFileService fileService,
                                  WeComArchiveDirectory directory, WeComFormApiClient formApi,
                                  ObjectMapper json) {
        this.syncService = syncService;
        this.repository = repository;
        this.fileRepository = fileRepository;
        this.fileService = fileService;
        this.directory = directory;
        this.formApi = formApi;
        this.json = json;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("archive", syncService.status());
        return result;
    }

    @PostMapping("/pull")
    public Map<String, Object> pull() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("pull", syncService.syncOnce());
        return result;
    }

    @GetMapping("/messages")
    public Map<String, Object> messages(@RequestParam(required = false) String roomId,
                                        @RequestParam(defaultValue = "20") int limit) {
        List<ArchiveMessage> rows = repository.recent(roomId, limit);
        List<Map<String, Object>> messages = new ArrayList<>();
        for (ArchiveMessage m : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("msgId", m.msgId());
            item.put("seq", m.seq());
            item.put("roomId", m.roomId());
            item.put("senderId", m.senderId());
            item.put("senderName", directory.displayUserName(m.senderId()));
            item.put("roomName", directory.displayGroupName(m.roomId()));
            item.put("msgType", m.msgType());
            item.put("action", m.action());
            item.put("msgTime", m.msgTime() == null ? "" : m.msgTime().toString().replace('T', ' '));
            try {
                JsonNode raw = json.readTree(m.rawJson());
                JsonNode content = raw.get(m.msgType());
                if (content != null) item.put("content", content);
                item.put("raw", raw);
            } catch (Exception e) {
                item.put("rawText", m.rawJson());
            }
            messages.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("count", messages.size());
        result.put("messages", messages);
        return result;
    }

    @GetMapping("/files/held")
    public Map<String, Object> heldFiles(@RequestParam(defaultValue = "100") int limit) {
        List<ArchiveFileTask> rows = fileService.heldFiles(limit);
        List<Map<String, Object>> files = new ArrayList<>();
        for (ArchiveFileTask task : rows) files.add(fileView(task));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("count", files.size());
        result.put("held", fileService.heldCount());
        result.put("files", files);
        return result;
    }

    @PostMapping("/files/{id}/process")
    public Map<String, Object> processHeldFile(@PathVariable long id) {
        boolean updated = fileService.processHeld(id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", updated);
        result.put("updated", updated ? 1 : 0);
        result.put("held", fileService.heldCount());
        return result;
    }

    @PostMapping("/files/{id}/dismiss")
    public Map<String, Object> dismissHeldFile(@PathVariable long id) {
        boolean updated = fileService.dismissHeld(id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", updated);
        result.put("updated", updated ? 1 : 0);
        result.put("held", fileService.heldCount());
        return result;
    }

    @GetMapping("/files")
    public Map<String, Object> files(@RequestParam(defaultValue = "50") int limit,
                                     @RequestParam(defaultValue = "false") boolean pendingOnly) {
        List<ArchiveFileTask> rows = fileRepository.recent(limit);
        List<Map<String, Object>> files = new ArrayList<>();
        for (ArchiveFileTask task : rows) {
            List<String> projectMissing = ArchiveMissingFields.projectMissing(json, task.missingJson());
            if (pendingOnly && (!"parsed".equals(task.parseStatus()) || projectMissing.isEmpty())) continue;
            files.add(fileView(task));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("count", files.size());
        result.put("files", files);
        result.put("stats", fileRepository.stats());
        return result;
    }

    @PostMapping("/files/scan")
    public Map<String, Object> scanFiles() {
        fileService.tick();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("stats", fileRepository.stats());
        return result;
    }

    @PostMapping("/files/{id}/retry")
    public Map<String, Object> retryFile(@PathVariable long id) {
        int updated = fileRepository.resetRetry(id, LocalDateTime.now());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", updated > 0);
        result.put("updated", updated);
        if (updated > 0) fileService.tick();
        return result;
    }

    @PostMapping("/files/{id}/notify")
    public Map<String, Object> notifyFile(@PathVariable long id) {
        int updated = fileRepository.resetNotify(id, LocalDateTime.now());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", updated > 0);
        result.put("updated", updated);
        if (updated > 0) fileService.tick();
        return result;
    }

    /** 群文件自动生成的表单列表，供自动表单工作台右侧「已生成表单」下载。 */
    @GetMapping("/forms")
    public Map<String, Object> generatedForms(@RequestParam(defaultValue = "100") int limit) {
        int safe = Math.max(1, Math.min(200, limit));
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();

        // 工作台里手动点「生成信息卡」后，结果保存在 Python 任务里；
        // 这里把已关联到群文件的 Python 生成结果也合并进来，避免只能看到后台自动生成的表单。
        try {
            JsonNode tasks = formApi.listTasks().path("tasks");
            if (tasks.isArray()) {
                for (JsonNode summary : tasks) {
                    if (byId.size() >= safe) break;
                    if (summary.path("generated_count").asInt(0) <= 0) continue;
                    String formTaskId = summary.path("id").asText("");
                    if (formTaskId.isBlank()) continue;
                    ArchiveFileTask task = fileRepository.findByFormTaskId(formTaskId);
                    if (task == null) continue;
                    try {
                        JsonNode detail = formApi.getTask(formTaskId);
                        JsonNode jobs = detail.path("last_jobs");
                        if (!jobs.isArray() || jobs.isEmpty()) jobs = detail.path("generated_files");
                        String generatedAt = prettyTime(summary.path("updated").asText(""));
                        if (generatedAt.isBlank()) {
                            generatedAt = task.updatedAt() == null ? "" : task.updatedAt().format(TIME);
                        }
                        if (jobs.isArray()) {
                            for (JsonNode job : jobs) {
                                String id = job.path("id").asText("");
                                if (id.isBlank() || byId.containsKey(id)) continue;
                                byId.put(id, generatedFormView(job, task, generatedAt));
                                if (byId.size() >= safe) break;
                            }
                        }
                    } catch (Exception ignored) {
                        // 单个 Python 任务读取失败不影响其他已生成表单
                    }
                }
            }
        } catch (Exception ignored) {
            // Python 暂时不可用时仍返回 Java 本地保存过的生成结果
        }

        for (ArchiveFileTask task : fileRepository.recent(200)) {
            if (byId.size() >= safe) break;
            JsonNode result = readJson(task.resultJson());
            JsonNode generated = result.path("generatedForms");
            if (!generated.isArray()) continue;
            for (JsonNode job : generated) {
                String id = job.path("id").asText("");
                if (id.isBlank() || byId.containsKey(id)) continue;
                byId.put(id, generatedFormView(job, task, job.path("generatedAt").asText("")));
                if (byId.size() >= safe) break;
            }
        }
        List<Map<String, Object>> forms = new ArrayList<>(byId.values());
        if (forms.size() > safe) forms = forms.subList(0, safe);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("count", forms.size());
        result.put("forms", forms);
        return result;
    }

    private Map<String, Object> generatedFormView(JsonNode job, ArchiveFileTask task, String generatedAt) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", job.path("id").asText(""));
        item.put("name", job.path("name").asText(""));
        String templateName = job.path("templateName").asText(job.path("template_name").asText(""));
        item.put("templateName", templateName);
        item.put("rows", job.path("rows").asInt(0));
        item.put("generatedAt", generatedAt == null ? "" : generatedAt);
        item.put("taskId", task.id());
        // 关联的 backend-python 任务 id：工作台“去修改”按它加载历史解析结果与人工修正
        item.put("formTaskId", task.formTaskId() == null ? "" : task.formTaskId());
        item.put("groupName", task.groupName());
        item.put("senderName", task.senderName());
        item.put("sourceFileName", task.fileName());
        item.put("sourceLabel", "根据" + task.groupName() + "内" + task.senderName() + "提供文件生成");
        item.put("validation", job.path("validation"));
        return item;
    }

    private static String prettyTime(String value) {
        if (value == null) return "";
        String time = value.trim().replace('T', ' ');
        return time.length() > 19 ? time.substring(0, 19) : time;
    }

    private Map<String, Object> fileView(ArchiveFileTask task) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", task.id());
        item.put("groupName", task.groupName());
        item.put("senderName", task.senderName());
        item.put("fileName", task.fileName());
        item.put("fileExt", task.fileExt());
        item.put("fileSize", task.fileSize());
        item.put("md5", task.md5());
        item.put("parseStatus", task.parseStatus());
        item.put("parsePercent", task.parsePercent());
        item.put("parseStage", task.parseStage());
        item.put("itemCount", task.itemCount());
        item.put("missing", parseArray(task.missingJson()));
        item.put("projectMissing", ArchiveMissingFields.projectMissing(json, task.missingJson()));
        item.put("missingText", task.missingText() == null ? "" : task.missingText());
        item.put("parseError", task.parseError());
        item.put("formTaskId", task.formTaskId());
        item.put("notifyStatus", task.notifyStatus());
        item.put("notifyError", task.notifyError());
        item.put("notifyText", task.notifyText() == null ? "" : task.notifyText());
        item.put("messageTime", task.messageTime() == null ? "" : task.messageTime().format(TIME));
        item.put("createdAt", task.createdAt() == null ? "" : task.createdAt().format(TIME));
        item.put("updatedAt", task.updatedAt() == null ? "" : task.updatedAt().format(TIME));
        return item;
    }

    private List<String> parseArray(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        try {
            JsonNode array = json.readTree(text);
            if (array.isArray()) for (JsonNode item : array) out.add(item.asText(""));
        } catch (Exception ignored) {
            // 非法 JSON 不影响列表接口
        }
        return out;
    }

    private JsonNode readJson(String text) {
        if (text == null || text.isBlank()) return json.createObjectNode();
        try {
            return json.readTree(text);
        } catch (Exception e) {
            return json.createObjectNode();
        }
    }
}
