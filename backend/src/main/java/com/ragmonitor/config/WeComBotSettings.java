package com.ragmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 企业微信「智能机器人」接入配置。
 *
 * <p>默认值取自 {@code application.yml}（可用环境变量覆盖），启动后由
 * {@link com.ragmonitor.service.SettingsService} 用数据库中的
 * {@code wecom.aibot.*} 配置刷新，因此设置页保存后无需重启。</p>
 *
 * <p>这里的 {@code bot-id} / {@code secret} 是智能机器人「API 模式 / 长连接」的凭证，
 * 不是群机器人 webhook 的 key，两者不要混用。</p>
 */
@Component
public class WeComBotSettings {
    private final boolean defaultEnabled;
    private final String defaultBotId;
    private final String defaultSecret;
    private final String defaultWsUrl;
    private final String defaultChatIds;
    private final boolean defaultReplyOnNoMatch;
    private final boolean defaultReplyOnError;
    private final int defaultMaxConcurrent;
    private final int defaultTimeoutSeconds;
    private final String defaultPlaceholder;

    private volatile boolean enabled;
    private volatile String botId = "";
    private volatile String secret = "";
    private volatile String wsUrl = "";
    private volatile Set<String> chatIds = Set.of();
    private volatile boolean replyOnNoMatch;
    private volatile boolean replyOnError;
    private volatile int maxConcurrent;
    private volatile int timeoutSeconds;
    private volatile String placeholder;

    public WeComBotSettings(
            @Value("${app.wecom.aibot.enabled:false}") boolean enabled,
            @Value("${app.wecom.aibot.bot-id:}") String botId,
            @Value("${app.wecom.aibot.secret:}") String secret,
            @Value("${app.wecom.aibot.ws-url:wss://openws.work.weixin.qq.com}") String wsUrl,
            @Value("${app.wecom.aibot.chat-ids:}") String chatIds,
            @Value("${app.wecom.aibot.reply-on-no-match:true}") boolean replyOnNoMatch,
            @Value("${app.wecom.aibot.reply-on-error:true}") boolean replyOnError,
            @Value("${app.wecom.aibot.max-concurrent:3}") int maxConcurrent,
            @Value("${app.wecom.aibot.timeout-seconds:60}") int timeoutSeconds,
            @Value("${app.wecom.aibot.placeholder:正在查询知识库，请稍等…}") String placeholder
    ) {
        this.defaultEnabled = enabled;
        this.defaultBotId = botId == null ? "" : botId.trim();
        this.defaultSecret = secret == null ? "" : secret.trim();
        this.defaultWsUrl = wsUrl == null || wsUrl.isBlank() ? "wss://openws.work.weixin.qq.com" : wsUrl.trim();
        this.defaultChatIds = chatIds == null ? "" : chatIds;
        this.defaultReplyOnNoMatch = replyOnNoMatch;
        this.defaultReplyOnError = replyOnError;
        this.defaultMaxConcurrent = Math.max(1, Math.min(20, maxConcurrent));
        this.defaultTimeoutSeconds = Math.max(10, Math.min(300, timeoutSeconds));
        this.defaultPlaceholder = placeholder == null || placeholder.isBlank()
                ? "正在查询知识库，请稍等…" : placeholder.trim();
        apply(enabled, this.defaultBotId, this.defaultSecret, this.defaultWsUrl, this.defaultChatIds,
                replyOnNoMatch, replyOnError, maxConcurrent, timeoutSeconds, this.defaultPlaceholder);
    }

    /** 用数据库配置覆盖默认值；缺省项回落到 application.yml 的默认值。 */
    public synchronized void refresh(Map<String, String> values) {
        apply(
                bool(values.get("wecom.aibot.enabled"), defaultEnabled),
                values.getOrDefault("wecom.aibot.bot_id", defaultBotId),
                values.getOrDefault("wecom.aibot.secret", defaultSecret),
                values.getOrDefault("wecom.aibot.ws_url", defaultWsUrl),
                values.getOrDefault("wecom.aibot.chat_ids", defaultChatIds),
                bool(values.get("wecom.aibot.reply_on_no_match"), defaultReplyOnNoMatch),
                bool(values.get("wecom.aibot.reply_on_error"), defaultReplyOnError),
                intValue(values.get("wecom.aibot.max_concurrent"), defaultMaxConcurrent),
                intValue(values.get("wecom.aibot.timeout_seconds"), defaultTimeoutSeconds),
                values.getOrDefault("wecom.aibot.placeholder", defaultPlaceholder)
        );
    }

    private void apply(boolean enabled, String botId, String secret, String wsUrl, String chatIds,
                       boolean replyOnNoMatch, boolean replyOnError, int maxConcurrent,
                       int timeoutSeconds, String placeholder) {
        this.enabled = enabled;
        this.botId = botId == null ? "" : botId.trim();
        this.secret = secret == null ? "" : secret.trim();
        this.wsUrl = wsUrl == null || wsUrl.isBlank() ? defaultWsUrl : wsUrl.trim();
        this.chatIds = parseChatIds(chatIds);
        this.replyOnNoMatch = replyOnNoMatch;
        this.replyOnError = replyOnError;
        this.maxConcurrent = Math.max(1, Math.min(20, maxConcurrent));
        this.timeoutSeconds = Math.max(10, Math.min(300, timeoutSeconds));
        this.placeholder = placeholder == null || placeholder.isBlank() ? defaultPlaceholder : placeholder.trim();
    }

    /** 支持逗号、分号、空格分隔，也兼容 JSON 数组被 String.valueOf 后的 "[a, b]" 形式。 */
    private static Set<String> parseChatIds(String text) {
        if (text == null || text.isBlank()) return Set.of();
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        String cleaned = text.replace("[", "").replace("]", "").replace("\"", "").replace("'", "");
        for (String item : cleaned.split("[,;\\s]+")) {
            String value = item.trim();
            if (!value.isEmpty()) ids.add(value);
        }
        return Collections.unmodifiableSet(ids);
    }

    private static boolean bool(String value, boolean fallback) {
        if (value == null) return fallback;
        return switch (value.trim().toLowerCase()) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> fallback;
        };
    }

    private static int intValue(String value, int fallback) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public String botId() {
        return botId;
    }

    public String secret() {
        return secret;
    }

    public String wsUrl() {
        return wsUrl;
    }

    public Set<String> chatIds() {
        return chatIds;
    }

    public boolean replyOnNoMatch() {
        return replyOnNoMatch;
    }

    public boolean replyOnError() {
        return replyOnError;
    }

    public int maxConcurrent() {
        return maxConcurrent;
    }

    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    public String placeholder() {
        return placeholder;
    }

    /** 是否具备建立长连接所需的全部凭证。 */
    public boolean configured() {
        return enabled && !botId.isBlank() && !secret.isBlank() && !wsUrl.isBlank();
    }
}
