package com.ragmonitor.wecom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragmonitor.config.WeComBotSettings;
import com.ragmonitor.config.WeComNotifySettings;
import com.ragmonitor.mapper.WeComMessageMapper;
import com.ragmonitor.model.WeComMessage;
import com.ragmonitor.service.AskService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * 群消息接入：把企业微信群里 {@code @机器人} 的文字问题接到现有问答链路。
 *
 * <p>与前端输入共用 {@link AskService#ask}，因此门禁、知识匹配、回复生成、工单沉淀、
 * 未命中通知的逻辑完全一致，只是渠道记为 {@code wecom}、客户端记为 {@code aibot}。</p>
 *
 * <p>回复使用智能机器人的流式气泡：先用 {@code finish=false} 占位（避免用户干等），
 * 处理完再用同一 stream id 发 {@code finish=true} 的终帧。终帧必须发，否则群里的
 * “正在输入”气泡会悬挂到平台超时。</p>
 */
@Slf4j
@Service
public class WeComBotService {
    public static final String CHANNEL = "wecom";
    public static final String CLIENT = "aibot";

    /** 群里 @机器人 时，正文可能带着“@机器人名 ”，提问前去掉；后面紧跟标点也要截断，避免把问题一起吃掉。 */
    private static final Pattern MENTION = Pattern.compile(
            "^[\\s\\u2005]*(?:@[^\\s@\\u2005，,。；;：:！!？?、]+(?:[，,。；;：:！!？?、]+|[\\s\\u2005]+|$))+");
    /** 群内自助查询 chatid 的命令（管理员把映射写入根目录 .env 的 WECOM_CHAT_NAMES_JSON）。 */
    private static final Set<String> GROUP_ID_COMMANDS = Set.of(
            "群id", "本群id", "获取群id", "获取群号", "群号", "本群号", "群编号", "本群编号");
    private static final int MAX_QUESTION_CHARS = 1000;
    private static final int MAX_REPLY_CHARS = 3000;

    private final WeComBotSettings settings;
    private final WeComNotifySettings notifySettings;
    private final WeComGateway gateway;
    private final AskService askService;
    private final WeComMessageMapper messages;
    private final ObjectMapper json;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    private final AtomicInteger active = new AtomicInteger();
    private final AtomicLong received = new AtomicLong();
    private final AtomicLong answered = new AtomicLong();
    private final AtomicLong noMatch = new AtomicLong();
    private final AtomicLong silent = new AtomicLong();
    private final AtomicLong duplicated = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    public WeComBotService(WeComBotSettings settings, WeComNotifySettings notifySettings,
                           WeComGateway gateway, AskService askService,
                           WeComMessageMapper messages, ObjectMapper json) {
        this.settings = settings;
        this.notifySettings = notifySettings;
        this.gateway = gateway;
        this.askService = askService;
        this.messages = messages;
        this.json = json;
    }

    @EventListener
    public void onInbound(WeComInboundEvent event) {
        if (!settings.configured() || event == null || event.body() == null) return;
        JsonNode body = event.body();
        String msgType = body.path("msgtype").asText("");
        if (!"text".equalsIgnoreCase(msgType)) {
            String streamId = streamId(body);
            if (!streamId.isBlank()) {
                gateway.sendReply(event.reqId(), streamBody(streamId, true, "目前只支持文字提问，请直接输入问题。"));
            }
            log.info("[wecom] 忽略非文字消息 msgType={}", msgType);
            return;
        }

        String chatType = body.path("chattype").asText("");
        String chatId = body.path("chatid").asText("");
        String userId = body.path("from").path("userid").asText("");
        String msgId = body.path("msgid").asText("");
        String question = clean(body.path("text").path("content").asText(""));
        if (question.isBlank()) return;
        if (!allowed(chatId)) {
            log.info("[wecom] 忽略未授权会话 chatType={} chatId={}", chatType, chatId);
            return;
        }

        if (msgId.isBlank()) msgId = "local-" + UUID.randomUUID().toString().replace("-", "");
        received.incrementAndGet();
        if (!claim(msgId, chatId, chatType, userId, question)) {
            duplicated.incrementAndGet();
            log.info("[wecom] 重复消息已忽略 msgId={}", msgId);
            return;
        }

        String commandReply = commandReply(question, chatId);
        if (commandReply != null) {
            String commandStreamId = streamId(body);
            if (commandStreamId.isBlank()) commandStreamId = UUID.randomUUID().toString().replace("-", "");
            gateway.sendReply(event.reqId(), streamBody(commandStreamId, false, "正在识别本群信息…"));
            gateway.sendReply(event.reqId(), streamBody(commandStreamId, true, commandReply));
            updateStatus(msgId, "command");
            log.info("[wecom] 已回复群ID查询命令 chatType={} chatId={} msgId={}", chatType, chatId, msgId);
            return;
        }

        String conversation = chatId.isBlank() ? "single:" + userId : chatId;
        String streamId = streamId(body);
        if (streamId.isBlank()) streamId = UUID.randomUUID().toString().replace("-", "");

        // 先挂占位气泡，再异步跑模型链路。
        gateway.sendReply(event.reqId(), streamBody(streamId, false, settings.placeholder()));
        log.info("[wecom] 收到提问 chatType={} chatId={} user={} msgId={}", chatType, chatId, userId, msgId);
        log.debug("[wecom] 提问原文：{}", question);

        final String finalStreamId = streamId;
        final String finalMsgId = msgId;
        final String finalConversation = conversation;
        workers.submit(() -> answer(event.reqId(), finalStreamId, question, userId, finalConversation, finalMsgId));
    }

    private void answer(String reqId, String streamId, String question, String asker,
                        String conversation, String msgId) {
        String status = "error";
        String content = "";
        long startedAt = System.currentTimeMillis();
        int running = active.incrementAndGet();
        try {
            Outcome outcome = running > Math.max(1, settings.maxConcurrent())
                    ? new Outcome("现在提问比较集中，请稍等十几秒再问一次。", "busy")
                    : resolveReply(question, asker, conversation);
            content = outcome.content();
            status = outcome.status();
        } catch (Exception e) {
            log.error("[wecom] 问答处理失败 msgId={} 问题={}", msgId, question, e);
            content = settings.replyOnError() ? errorText() : "";
            status = "error";
        } finally {
            active.decrementAndGet();
        }
        try {
            try {
                gateway.sendReply(reqId, streamBody(streamId, true, limit(content)));
            } catch (Exception e) {
                log.warn("[wecom] 发送终帧失败 msgId={}：{}", msgId, e.getMessage());
            }
            updateStatus(msgId, status);
        } finally {
            switch (status) {
                case "answered" -> answered.incrementAndGet();
                case "no_match" -> noMatch.incrementAndGet();
                case "silent" -> silent.incrementAndGet();
                default -> failed.incrementAndGet();
            }
            log.info("[wecom] 处理完成 msgId={} status={} 耗时={}ms", msgId, status,
                    System.currentTimeMillis() - startedAt);
        }
    }

    private Outcome resolveReply(String question, String asker, String conversation) throws Exception {
        Future<Map<String, Object>> future = workers.submit(
                () -> askService.ask(question, asker, conversation, CHANNEL, CLIENT, false));
        Map<String, Object> result;
        try {
            result = future.get(Math.max(10, settings.timeoutSeconds()), TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new IllegalStateException("问答处理超时（" + settings.timeoutSeconds() + " 秒）", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(cause == null ? e.getMessage() : cause.getMessage(), cause);
        }

        String reply = text(result.get("reply"));
        String intent = text(result.get("intent"));
        String mode = text(result.get("mode"));
        if ("no_match".equals(mode)) {
            // 语义没命中：reply 是模型生成的一句友好告知（生成失败时 AskService 已回退固定文案），
            // 按 reply_on_no_match 配置决定发不发；统计上仍记为 no_match。
            return new Outcome(settings.replyOnNoMatch() ? reply : "", "no_match");
        }
        if (!reply.isBlank()) return new Outcome(reply, "answered");
        if (!AskService.INTENT_KNOWLEDGE.equals(intent)) {
            // 事务性消息/闲聊按设计保持静默，只沉淀工单并通知项目组。
            return new Outcome("", "silent");
        }
        if ("llm_error".equals(mode)) {
            return new Outcome(settings.replyOnError() ? errorText() : "", "error");
        }
        return new Outcome(settings.replyOnNoMatch() ? noMatchText() : "", "no_match");
    }

    private String noMatchText() {
        return notifySettings.notifyOnFallback() && !notifySettings.webhookUrl().isBlank()
                ? "这个问题我先记下了，已通知项目组，稍后会有同事回复你。"
                : "这个问题我先记下了，稍后会有同事回复你。";
    }

    private static String errorText() {
        return "抱歉，机器人暂时查询不了，已记下这个问题，稍后由人工同事回复。";
    }

    private ObjectNode streamBody(String id, boolean finish, String content) {
        ObjectNode body = json.createObjectNode();
        body.put("msgtype", "stream");
        ObjectNode stream = body.putObject("stream");
        stream.put("id", id);
        stream.put("finish", finish);
        stream.put("content", content == null ? "" : content);
        return body;
    }

    private boolean allowed(String chatId) {
        Set<String> allowed = settings.chatIds();
        if (allowed.isEmpty()) return true;
        return !chatId.isBlank() && allowed.contains(chatId);
    }

    private boolean claim(String msgId, String chatId, String chatType, String userId, String content) {
        WeComMessage row = new WeComMessage();
        row.setMsgId(msgId.length() > 128 ? msgId.substring(0, 128) : msgId);
        row.setChatId(trim(chatId, 128));
        row.setChatType(trim(chatType, 16));
        row.setUserId(trim(userId, 64));
        row.setContent(trim(content, 4000));
        row.setStatus("received");
        row.setCreatedAt(LocalDateTime.now());
        try {
            return messages.insertIgnore(row) > 0;
        } catch (Exception e) {
            // 去重表不可用时宁可多答一次，也不要因为数据库问题把用户晾着。
            log.warn("[wecom] 消息去重入库失败，按新消息处理：{}", e.getMessage());
            return true;
        }
    }

    private void updateStatus(String msgId, String status) {
        try {
            messages.updateStatus(msgId, trim(status, 32));
        } catch (Exception e) {
            log.debug("[wecom] 更新消息状态失败 msgId={}: {}", msgId, e.getMessage());
        }
    }

    private static String clean(String raw) {
        String text = raw == null ? "" : raw.replace('\u2005', ' ').replace('\u00A0', ' ').trim();
        text = MENTION.matcher(text).replaceFirst("").trim();
        return text.length() > MAX_QUESTION_CHARS ? text.substring(0, MAX_QUESTION_CHARS) : text;
    }

    private static String streamId(JsonNode body) {
        return body.path("stream").path("id").asText("");
    }

    /** 群内「@小蚁 群ID」→ 回复本群 chatid；单聊没有群ID。 */
    private static String commandReply(String question, String chatId) {
        String normalized = question == null ? "" : question
                .replaceAll("[\\s\\u2005，,。；;：:！!？?、]+", "")
                .toLowerCase(Locale.ROOT);
        if (!GROUP_ID_COMMANDS.contains(normalized)) return null;
        if (chatId == null || chatId.isBlank()) return "当前是单聊会话，没有群ID。";
        return "本群ID：" + chatId;
    }

    private static String limit(String text) {
        if (text == null || text.isBlank()) return "";
        return text.length() > MAX_REPLY_CHARS ? text.substring(0, MAX_REPLY_CHARS) + "…" : text;
    }

    private static String trim(String value, int max) {
        if (value == null) return "";
        return value.length() > max ? value.substring(0, max) : value;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("received", received.get());
        result.put("answered", answered.get());
        result.put("no_match", noMatch.get());
        result.put("silent", silent.get());
        result.put("duplicated", duplicated.get());
        result.put("failed", failed.get());
        result.put("active", active.get());
        return result;
    }

    private record Outcome(String content, String status) {
    }

    @PreDestroy
    public void shutdown() {
        workers.shutdownNow();
    }
}
