package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.config.WeComArchiveSettings;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地定时拉取会话存档。
 *
 * <p>游标保存在 MySQL，每次成功处理完一页才推进；失败或代理不可用时游标不动，
 * 下一轮从原位置重试。本项目只在运行时采集，不保证应用关闭期间的数据完整性。</p>
 */
@Slf4j
@Service
public class WeComArchiveSyncService {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WeComArchiveSettings settings;
    private final WeComArchiveClient client;
    private final WeComArchiveRepository repository;
    private final ObjectMapper json;

    private volatile long lastAttemptAt;
    private volatile long lastSuccessAt;
    private volatile String lastError = "";
    private volatile long lastErrorAt;
    private volatile Map<String, Object> lastResult = Map.of();
    private long lastErrorLogAt;
    private String lastErrorLogged = "";

    public WeComArchiveSyncService(WeComArchiveSettings settings, WeComArchiveClient client,
                                   WeComArchiveRepository repository, ObjectMapper json) {
        this.settings = settings;
        this.client = client;
        this.repository = repository;
        this.json = json;
    }

    @PostConstruct
    public void logStartup() {
        if (!settings.enabled()) {
            log.info("[wecom-archive] 会话存档本地轮询未启用（WECOM_ARCHIVE_ENABLED=false）");
            return;
        }
        log.info("[wecom-archive] 本地轮询已启用 interval={}ms pageSize={} proxy={} 群过滤={}",
                settings.pollIntervalMs(), settings.pageSize(),
                settings.proxy().isBlank() ? "不使用" : settings.proxy(),
                settings.roomIds().isEmpty() ? "全部群" : settings.roomIds().size() + " 个群");
    }

    @Scheduled(fixedDelayString = "${app.wecom.archive.poll-interval-ms:5000}",
            initialDelayString = "${app.wecom.archive.initial-delay-ms:3000}")
    public void scheduledPull() {
        if (!settings.enabled()) return;
        Map<String, Object> result = syncOnce();
        if (Boolean.TRUE.equals(result.get("ok"))) {
            lastErrorLogged = "";
        } else {
            logErrorRateLimited(String.valueOf(result.getOrDefault("error", "未知错误")));
        }
    }

    /**
     * 立即同步一次。可被定时任务或手工接口调用，同一时刻只允许一个同步在跑。
     */
    public synchronized Map<String, Object> syncOnce() {
        lastAttemptAt = System.currentTimeMillis();
        if (!settings.enabled()) {
            Map<String, Object> skipped = new LinkedHashMap<>();
            skipped.put("ok", true);
            skipped.put("skipped", "disabled");
            lastResult = skipped;
            return skipped;
        }
        if (!settings.configured()) {
            String error = "会话存档配置不完整（需要 WECOM_ARCHIVE_ENABLED / WECOM_CORP_ID / WECOM_ARCHIVE_SECRET / "
                    + "WECOM_PRIVATE_KEY_PEM_BASE64 或 WECOM_PRIVATE_KEY_PATH / WECOM_SDK_LIBRARY_PATH）";
            return fail(error, null, 0, 0);
        }

        long startSeq;
        long seq;
        int fetched = 0;
        int inserted = 0;
        int pages = 0;
        int skipped = 0;
        long started = System.currentTimeMillis();
        try {
            startSeq = repository.loadCursor();
            seq = startSeq;
            while (pages < settings.maxPagesPerRun()) {
                WeComArchiveClient.ChatPage page = client.pull(seq, settings.pageSize());
                pages++;
                if (page.isEmpty()) break;

                List<ArchiveMessage> rows = new ArrayList<>();
                long maxSeq = seq;
                for (WeComArchiveClient.EncryptedRecord record : page.records()) {
                    maxSeq = Math.max(maxSeq, record.seq());
                    String plain = client.decrypt(record);
                    JsonNode msg;
                    try {
                        msg = json.readTree(plain);
                    } catch (Exception e) {
                        throw new WeComArchiveException(-1,
                                "解密后的消息不是合法 JSON seq=" + record.seq(), e);
                    }
                    String roomId = msg.path("roomid").asText("");
                    if (roomId.isBlank() && !settings.includeDirect()) {
                        skipped++;
                        continue;
                    }
                    if (!settings.roomIds().isEmpty() && !settings.roomIds().contains(roomId)) {
                        skipped++;
                        continue;
                    }
                    long msgTimeMs = msg.path("msgtime").asLong(0L);
                    LocalDateTime msgTime = msgTimeMs > 0
                            ? LocalDateTime.ofInstant(Instant.ofEpochMilli(msgTimeMs), ZoneId.systemDefault())
                            : null;
                    String msgId = record.msgId().isBlank() ? "seq-" + record.seq() : record.msgId();
                    rows.add(new ArchiveMessage(
                            msgId,
                            record.seq(),
                            roomId,
                            msg.path("from").asText(""),
                            msg.path("msgtype").asText(""),
                            msg.path("action").asText(""),
                            msgTime,
                            plain
                    ));
                }
                inserted += repository.savePage(rows, maxSeq);
                fetched += page.records().size();
                seq = maxSeq;
                if (page.records().size() < settings.pageSize()) break;
            }
        } catch (Exception e) {
            String error = describe(e);
            return fail(error, e, fetched, inserted);
        }

        long duration = System.currentTimeMillis() - started;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("cursorBefore", startSeq);
        result.put("cursorAfter", seq);
        result.put("pages", pages);
        result.put("fetched", fetched);
        result.put("inserted", inserted);
        result.put("skipped", skipped);
        result.put("durationMs", duration);
        lastResult = result;
        lastError = "";
        lastSuccessAt = System.currentTimeMillis();
        if (fetched > 0) {
            log.info("[wecom-archive] 拉取完成 pages={} fetched={} inserted={} skipped={} cursor={}->{} 耗时={}ms",
                    pages, fetched, inserted, skipped, startSeq, seq, duration);
        } else {
            log.debug("[wecom-archive] 暂无新消息 cursor={} 耗时={}ms", seq, duration);
        }
        return result;
    }

    private Map<String, Object> fail(String error, Exception e, int fetched, int inserted) {
        lastError = error;
        lastErrorAt = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", false);
        result.put("error", error);
        if (e instanceof WeComArchiveException w && w.code() != -1) {
            result.put("errorCode", w.code());
        }
        result.put("fetched", fetched);
        result.put("inserted", inserted);
        lastResult = result;
        return result;
    }

    private static String describe(Exception e) {
        if (e instanceof WeComArchiveException w && w.code() != -1) {
            return "[" + w.code() + "] " + w.getMessage();
        }
        String message = e.getMessage();
        return e.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }

    private void logErrorRateLimited(String error) {
        long now = System.currentTimeMillis();
        if (error.equals(lastErrorLogged) && now - lastErrorLogAt < 30_000L) return;
        log.warn("[wecom-archive] 拉取失败：{}", error);
        lastErrorLogged = error;
        lastErrorLogAt = now;
    }

    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", settings.enabled());
        out.put("configured", settings.configured());
        out.put("proxy", settings.proxy().isBlank() ? "" : settings.proxy());
        out.put("proxyAuthConfigured", !settings.proxyUsername().isBlank());
        out.put("publicKeyVersion", settings.publicKeyVersion());
        out.put("pollIntervalMs", settings.pollIntervalMs());
        out.put("pageSize", settings.pageSize());
        out.put("roomFilterCount", settings.roomIds().size());
        out.put("nativeLoaded", ArchiveNativeLoader.isLoaded());
        out.put("lastAttemptAt", format(lastAttemptAt));
        out.put("lastSuccessAt", format(lastSuccessAt));
        out.put("lastErrorAt", format(lastErrorAt));
        out.put("lastError", lastError);
        try {
            out.put("cursor", repository.loadCursor());
            out.putAll(repository.stats());
        } catch (Exception e) {
            out.put("dbError", e.getMessage());
        }
        out.put("lastResult", lastResult);
        return out;
    }

    private static String format(long epochMs) {
        if (epochMs <= 0) return "";
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneId.systemDefault()).format(TIME_FORMAT);
    }
}
