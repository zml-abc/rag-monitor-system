package com.ragmonitor.wecom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.config.WeComNotifySettings;
import com.ragmonitor.model.Ticket;
import com.ragmonitor.service.TicketService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 把「机器人答不上来」的工单提醒推到项目组群（群机器人 webhook）。
 *
 * <p>企微群机器人 webhook 是单向的：只负责把提醒发出去，群里人的回复仍需项目组自己看。
 * 平台硬限 20 条/分钟，这里做本地限流，超过就跳过——工单本身已在数据库里，不会丢。</p>
 */
@Slf4j
@Service
public class WeComNotifier {
    private static final int MAX_PER_MINUTE = 20;
    private static final int MAX_CHARS = 1800;

    private final WeComNotifySettings settings;
    private final TicketService ticketService;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    private final Deque<Long> recent = new ArrayDeque<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    public WeComNotifier(WeComNotifySettings settings, TicketService ticketService, ObjectMapper json) {
        this.settings = settings;
        this.ticketService = ticketService;
        this.json = json;
    }

    /** 当前配置下是否会把提醒发到群里（用于给群里的用户一句准确的话）。 */
    public boolean willNotify() {
        return settings.notifyOnFallback() && !settings.webhookUrl().isBlank();
    }

    /** 异步入队，避免群机器人 webhook 的网络耗时拖慢问答响应。 */
    public void notifyFallbackAsync(Ticket ticket, String notice) {
        if (ticket == null || notice == null || notice.isBlank()) return;
        if (!willNotify()) {
            log.info("[wecom] 未配置内部群 webhook 或已关闭通知，工单 {} 只入库不推送", ticket.getId());
            return;
        }
        workers.submit(() -> {
            boolean sent = notifyFallback(ticket, notice);
            try {
                ticketService.markNotifyState(ticket.getId(), sent ? "sent" : "skipped");
            } catch (Exception e) {
                log.debug("[wecom] 更新工单 {} 通知状态失败：{}", ticket.getId(), e.getMessage());
            }
        });
    }

    /**
     * 推送一条工单提醒。
     *
     * @return true 表示企微返回 errcode=0
     */
    private boolean notifyFallback(Ticket ticket, String notice) {
        if (ticket == null || notice == null || notice.isBlank()) return false;
        String webhook = settings.webhookUrl();
        if (webhook.isBlank()) {
            log.info("[wecom] 未配置内部群 webhook，工单 {} 只入库不推送", ticket.getId());
            return false;
        }
        if (!acquire()) {
            log.warn("[wecom] 内部群通知超过 20 条/分钟限频，工单 {} 未推送", ticket.getId());
            return false;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("msgtype", "text");
            body.put("text", Map.of("content", truncate(notice)));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(webhook))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = json.readTree(response.body());
            int errcode = root.path("errcode").asInt(-1);
            if (errcode == 0) {
                log.info("[wecom] 工单 {} 已推送到项目组群", ticket.getId());
                return true;
            }
            log.warn("[wecom] 工单 {} 推送失败 errcode={} errmsg={}", ticket.getId(), errcode,
                    root.path("errmsg").asText(""));
            return false;
        } catch (Exception e) {
            log.warn("[wecom] 工单 {} 推送异常：{}", ticket.getId(), e.getMessage());
            return false;
        }
    }

    private synchronized boolean acquire() {
        long now = System.currentTimeMillis();
        while (!recent.isEmpty() && now - recent.peekFirst() > 60_000L) {
            recent.pollFirst();
        }
        if (recent.size() >= MAX_PER_MINUTE) return false;
        recent.addLast(now);
        return true;
    }

    private static String truncate(String text) {
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) + "…" : text;
    }

    @PreDestroy
    public void shutdown() {
        workers.shutdownNow();
    }
}
