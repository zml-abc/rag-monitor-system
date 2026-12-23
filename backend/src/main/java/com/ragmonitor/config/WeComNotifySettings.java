package com.ragmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 内部群通知配置（群机器人 webhook）。
 *
 * <p>只负责「机器人答不上来时提醒项目组」这一条单向推送。接收群消息由
 * {@link WeComBotSettings} 的智能机器人长连接负责，两者是不同通道。</p>
 */
@Component
public class WeComNotifySettings {
    private final String defaultWebhookUrl;
    private final boolean defaultNotifyOnFallback;

    private volatile String webhookUrl;
    private volatile boolean notifyOnFallback;

    public WeComNotifySettings(
            @Value("${app.wecom.webhook-url:}") String webhookUrl,
            @Value("${app.wecom.notify-on-fallback:true}") boolean notifyOnFallback
    ) {
        this.defaultWebhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.defaultNotifyOnFallback = notifyOnFallback;
        this.webhookUrl = this.defaultWebhookUrl;
        this.notifyOnFallback = notifyOnFallback;
    }

    public synchronized void refresh(String webhookUrl, boolean notifyOnFallback) {
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.notifyOnFallback = notifyOnFallback;
    }

    public String webhookUrl() {
        return webhookUrl;
    }

    public boolean notifyOnFallback() {
        return notifyOnFallback;
    }

    public String defaultWebhookUrl() {
        return defaultWebhookUrl;
    }

    public boolean defaultNotifyOnFallback() {
        return defaultNotifyOnFallback;
    }
}
