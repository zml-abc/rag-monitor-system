package com.ragmonitor.wecom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragmonitor.config.WeComBotSettings;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 企业微信智能机器人「长连接」网关。
 *
 * <p>协议（2026 年实测口径）：</p>
 * <ol>
 *   <li>连上 {@code wss://openws.work.weixin.qq.com}；</li>
 *   <li>发 {@code aibot_subscribe}（bot_id + secret）并等待平台 ack；</li>
 *   <li>平台通过 {@code aibot_msg_callback} / {@code aibot_event_callback} 下发消息；</li>
 *   <li>用 {@code aibot_respond_msg} + 原 {@code req_id} 回复，文本类机器人用
 *       {@code msgtype=stream}（AI 型智能机器人会拒绝 {@code text} 帧，errcode 40008）；</li>
 *   <li>每 30 秒 {@code ping} 保活，75 秒收不到任何入站帧即重连，断线按 1s/2s/4s… 退避；</li>
 *   <li>{@code disconnected_event} 表示同一机器人已有新连接接管，本实例主动停下，不再抢连。</li>
 * </ol>
 *
 * <p>本类只负责连接、收发帧和状态，不依赖任何业务服务：入站帧通过 Spring 事件发布，
 * 由 {@link WeComBotService} 消费，避免循环依赖。</p>
 */
@Slf4j
@Component
public class WeComGateway {
    public enum State {STOPPED, CONNECTING, SUBSCRIBING, READY, RECONNECT_WAIT}

    private static final String CMD_SUBSCRIBE = "aibot_subscribe";
    private static final String CMD_PING = "ping";
    private static final String CMD_RESPOND = "aibot_respond_msg";
    private static final String CMD_SEND = "aibot_send_msg";
    private static final String CMD_MSG_CALLBACK = "aibot_msg_callback";
    private static final String CMD_EVENT_CALLBACK = "aibot_event_callback";
    private static final String EVENT_DISCONNECTED = "disconnected_event";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WeComBotSettings settings;
    private final ObjectMapper json;
    private final ApplicationEventPublisher events;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "wecom-aibot-scheduler");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService writer = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "wecom-aibot-writer");
        thread.setDaemon(true);
        return thread;
    });

    private final AtomicReference<State> state = new AtomicReference<>(State.STOPPED);
    private final AtomicLong sentFrames = new AtomicLong();
    private final AtomicLong receivedFrames = new AtomicLong();
    private final AtomicLong reconnects = new AtomicLong();
    private final ConcurrentHashMap<String, CompletableFuture<Integer>> pendingAcks = new ConcurrentHashMap<>();
    /** 连接代数：用于丢弃 stop/restart 之后旧连接迟到的回调。 */
    private final AtomicLong generation = new AtomicLong();

    private final Object lifecycle = new Object();
    private volatile WebSocket socket;
    private volatile boolean purposefulStop = true;
    private volatile ScheduledFuture<?> heartbeat;
    private volatile ScheduledFuture<?> reconnect;
    private volatile int reconnectAttempt;
    private volatile long lastInboundAt;
    private volatile LocalDateTime lastInboundAtTime;
    private volatile String lastError = "";
    private volatile LocalDateTime connectedAt;

    public WeComGateway(WeComBotSettings settings, ObjectMapper json, ApplicationEventPublisher events) {
        this.settings = settings;
        this.json = json;
        this.events = events;
    }

    /** 启动（已在运行则忽略）。未配置凭证时直接停下。 */
    public void start() {
        synchronized (lifecycle) {
            if (state.get() != State.STOPPED) return;
            if (!settings.configured()) {
                log.warn("[wecom] 缺少 bot_id/secret，智能机器人长连接未启动");
                return;
            }
            purposefulStop = false;
            lastError = "";
            reconnectAttempt = 0;
            state.set(State.CONNECTING);
            connect();
        }
    }

    /** 主动停止（不重连）。 */
    public void stop() {
        synchronized (lifecycle) {
            purposefulStop = true;
            generation.incrementAndGet();
            state.set(State.STOPPED);
            cancel(heartbeat);
            cancel(reconnect);
            connectedAt = null;
            closeSocket();
        }
    }

    /** 手动重启：先停再连，用于修改配置或「被接管」后恢复。 */
    public void restart() {
        stop();
        start();
    }

    /** 回复一帧消息（异步串行发送，不阻塞回调线程）。 */
    public void sendReply(String reqId, ObjectNode body) {
        if (reqId == null || reqId.isBlank() || body == null) return;
        ObjectNode frame = json.createObjectNode();
        frame.put("cmd", CMD_RESPOND);
        frame.putObject("headers").put("req_id", reqId);
        frame.set("body", body);
        enqueue(frame.toString());
    }

    /**
     * 不依赖用户回调的主动群推送（aibot_send_msg）。
     *
     * <p>企业微信要求该会话此前有用户给机器人发过消息。返回的 future 以平台 ack 的
     * errcode 完成；连接未就绪时返回 -2。</p>
     */
    public CompletableFuture<Integer> sendProactiveMarkdown(String chatId, String markdown) {
        if (chatId == null || chatId.isBlank() || markdown == null || markdown.isBlank()) {
            return CompletableFuture.completedFuture(-1);
        }
        if (state.get() != State.READY) {
            return CompletableFuture.completedFuture(-2);
        }
        String reqId = randomId();
        ObjectNode frame = json.createObjectNode();
        frame.put("cmd", CMD_SEND);
        frame.putObject("headers").put("req_id", reqId);
        ObjectNode body = frame.putObject("body");
        body.put("chatid", chatId);
        body.put("chat_type", 2);
        body.put("msgtype", "markdown");
        body.putObject("markdown").put("content", markdown);
        CompletableFuture<Integer> future = new CompletableFuture<>();
        pendingAcks.put(reqId, future);
        future.whenComplete((code, error) -> pendingAcks.remove(reqId));
        enqueue(frame.toString());
        return future;
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", state.get().name().toLowerCase(Locale.ROOT));
        result.put("connected", state.get() == State.READY);
        result.put("connected_at", connectedAt == null ? "" : connectedAt.format(TIME));
        result.put("last_inbound_at", lastInboundAtTime == null ? "" : lastInboundAtTime.format(TIME));
        result.put("last_error", lastError);
        result.put("sent_frames", sentFrames.get());
        result.put("received_frames", receivedFrames.get());
        result.put("reconnects", reconnects.get());
        return result;
    }

    private void connect() {
        synchronized (lifecycle) {
            if (purposefulStop) return;
            long currentGeneration = generation.incrementAndGet();
            state.set(State.CONNECTING);
            try {
                http.newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(15))
                        .buildAsync(URI.create(settings.wsUrl()), new Listener())
                        .whenComplete((webSocket, error) -> {
                            if (currentGeneration != generation.get()) {
                                if (webSocket != null) {
                                    try {
                                        webSocket.abort();
                                    } catch (Exception ignored) {
                                        // 已失效的连接，关闭失败可忽略
                                    }
                                }
                                return;
                            }
                            if (error != null) {
                                fail("建立连接失败：" + message(error));
                                return;
                            }
                            socket = webSocket;
                            state.set(State.SUBSCRIBING);
                            subscribe();
                        });
            } catch (Exception e) {
                fail("建立连接异常：" + message(e));
            }
        }
    }

    private void subscribe() {
        ObjectNode frame = json.createObjectNode();
        frame.put("cmd", CMD_SUBSCRIBE);
        frame.putObject("headers").put("req_id", randomId());
        ObjectNode body = frame.putObject("body");
        body.put("bot_id", settings.botId());
        body.put("secret", settings.secret());
        enqueue(frame.toString());
    }

    private void ping() {
        ObjectNode frame = json.createObjectNode();
        frame.put("cmd", CMD_PING);
        frame.putObject("headers").put("req_id", randomId());
        enqueue(frame.toString());
    }

    private void enqueue(String frame) {
        if (state.get() == State.STOPPED) return;
        writer.submit(() -> {
            WebSocket current = socket;
            if (current == null) return;
            try {
                current.sendText(frame, true).get(10, TimeUnit.SECONDS);
                sentFrames.incrementAndGet();
            } catch (Exception e) {
                if (!purposefulStop) {
                    log.warn("[wecom] 发送帧失败：{}", message(e));
                    fail(current, "发送失败：" + message(e));
                }
            }
        });
    }

    private void handleFrame(String text) {
        receivedFrames.incrementAndGet();
        lastInboundAt = System.currentTimeMillis();
        lastInboundAtTime = LocalDateTime.now();
        JsonNode root;
        try {
            root = json.readTree(text);
        } catch (Exception e) {
            log.warn("[wecom] 入站帧不是合法 JSON：{}", message(e));
            return;
        }
        if (root.has("errcode")) {
            handleAck(root);
            return;
        }
        String cmd = root.path("cmd").asText("");
        String reqId = root.path("headers").path("req_id").asText("");
        JsonNode body = root.path("body");
        if (CMD_MSG_CALLBACK.equals(cmd)) {
            if (body.isMissingNode() || body.isNull()) {
                log.warn("[wecom] 消息帧缺少 body");
                return;
            }
            try {
                events.publishEvent(new WeComInboundEvent(cmd, reqId, body));
            } catch (Exception e) {
                log.error("[wecom] 消息处理事件发布失败：{}", message(e), e);
            }
            return;
        }
        if (CMD_EVENT_CALLBACK.equals(cmd)) {
            String type = body.path("event").path("eventtype").asText(body.path("eventtype").asText(""));
            if (EVENT_DISCONNECTED.equals(type)) {
                log.warn("[wecom] 机器人长连接被新连接接管，本实例停止接消息；如需恢复请调用 /api/wecom/reconnect");
                purposefulStop = true;
                generation.incrementAndGet();
                synchronized (lifecycle) {
                    state.set(State.STOPPED);
                    cancel(heartbeat);
                    cancel(reconnect);
                    connectedAt = null;
                    closeSocket();
                }
                lastError = "已被新的机器人连接接管";
                return;
            }
            log.debug("[wecom] 忽略事件帧 type={}", type);
        }
    }

    private void handleAck(JsonNode root) {
        int errcode = root.path("errcode").asInt(-1);
        String errmsg = root.path("errmsg").asText("");
        String reqId = root.path("headers").path("req_id").asText("");
        if (!reqId.isBlank()) {
            CompletableFuture<Integer> future = pendingAcks.remove(reqId);
            if (future != null) future.complete(errcode);
        }
        if (state.get() == State.SUBSCRIBING) {
            if (errcode == 0) {
                synchronized (lifecycle) {
                    if (purposefulStop) return;
                    state.set(State.READY);
                    connectedAt = LocalDateTime.now();
                    lastInboundAt = System.currentTimeMillis();
                    reconnectAttempt = 0;
                    lastError = "";
                    startHeartbeat();
                }
                log.info("[wecom] 智能机器人长连接已就绪 bot_id={}…", mask(settings.botId()));
            } else {
                fail("订阅被拒绝 errcode=" + errcode + " errmsg=" + errmsg);
            }
            return;
        }
        if (errcode != 0) {
            log.warn("[wecom] 平台返回错误 errcode={} errmsg={}", errcode, errmsg);
        }
    }

    private void startHeartbeat() {
        cancel(heartbeat);
        heartbeat = scheduler.scheduleAtFixedRate(this::heartbeatTick, 30, 30, TimeUnit.SECONDS);
    }

    private void heartbeatTick() {
        if (state.get() != State.READY) return;
        if (System.currentTimeMillis() - lastInboundAt > 75_000L) {
            fail("心跳超时：75 秒未收到平台任何帧");
            return;
        }
        ping();
    }

    private void fail(String reason) {
        fail(null, reason);
    }

    /**
     * @param source 触发失败的连接；非空时只有它仍是当前连接才处理，避免旧连接关闭事件
     *               把刚建立的新连接一起打断。
     */
    private void fail(WebSocket source, String reason) {
        synchronized (lifecycle) {
            if (purposefulStop) return;
            if (source != null && source != socket) return;
            lastError = reason;
            if (state.get() == State.RECONNECT_WAIT) return;
            state.set(State.RECONNECT_WAIT);
            cancel(heartbeat);
            connectedAt = null;
            closeSocket();
            int attempt = reconnectAttempt++;
            long delaySeconds = Math.min(30L, 1L << Math.min(attempt, 5));
            log.warn("[wecom] {}，{} 秒后重连（第 {} 次）", reason, delaySeconds, attempt + 1);
            reconnects.incrementAndGet();
            reconnect = scheduler.schedule(() -> {
                synchronized (lifecycle) {
                    if (!purposefulStop && state.get() == State.RECONNECT_WAIT) {
                        reconnect = null;
                        connect();
                    }
                }
            }, delaySeconds, TimeUnit.SECONDS);
        }
    }

    private void closeSocket() {
        WebSocket current = socket;
        socket = null;
        if (current == null) return;
        try {
            current.abort();
        } catch (Exception ignored) {
            // 关闭失败不影响重连
        }
    }

    private static void cancel(ScheduledFuture<?> future) {
        if (future != null) future.cancel(false);
    }

    private static String randomId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String message(Throwable error) {
        if (error == null) return "未知错误";
        String value = error.getMessage();
        return value == null || value.isBlank() ? error.getClass().getSimpleName() : value;
    }

    private static String mask(String value) {
        if (value == null || value.isBlank()) return "";
        return value.length() <= 4 ? "…" : "…" + value.substring(value.length() - 4);
    }

    @PreDestroy
    public void shutdown() {
        stop();
        scheduler.shutdownNow();
        writer.shutdownNow();
    }

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder inbound = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            inbound.append(data);
            if (last) {
                String text = inbound.toString();
                inbound.setLength(0);
                try {
                    handleFrame(text);
                } catch (Exception e) {
                    log.warn("[wecom] 处理入站帧异常：{}", message(e));
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            fail(webSocket, "连接关闭 code=" + statusCode + " reason=" + reason);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            fail(webSocket, "连接异常：" + message(error));
        }
    }
}
