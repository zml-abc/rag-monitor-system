package com.ragmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 大模型运行时配置。
 *
 * <p>启动时取自 application.yml 的默认值，之后可由 {@code SettingsService} 用数据库里
 * 的配置刷新。{@code LlmClient} 每次调用都读取当前值，从而做到“保存设置立即生效”，
 * 不需要重启服务。</p>
 */
@Component
public class LlmSettings {
    private volatile String baseUrl;
    private volatile String apiKey;
    private volatile String model;
    private volatile boolean enabled;
    private volatile int timeoutSeconds;
    private final int maxTokens;

    public LlmSettings(
            @Value("${app.llm.base-url:}") String baseUrl,
            @Value("${app.llm.api-key:}") String apiKey,
            @Value("${app.llm.model:deepseek-chat}") String model,
            @Value("${app.llm.enabled:true}") boolean enabled,
            @Value("${app.llm.timeout-seconds:20}") int timeoutSeconds,
            @Value("${app.llm.max-tokens:300}") int maxTokens
    ) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "deepseek-chat" : model.trim();
        this.enabled = enabled;
        this.timeoutSeconds = Math.max(3, timeoutSeconds);
        this.maxTokens = Math.max(1, maxTokens);
    }

    /** 用最新配置覆盖运行时值；空值按“未配置”处理，由 available() 统一判断。 */
    public void apply(String baseUrl, String apiKey, String model, boolean enabled, int timeoutSeconds) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "deepseek-chat" : model.trim();
        this.enabled = enabled;
        this.timeoutSeconds = Math.max(3, timeoutSeconds);
    }

    public boolean available() {
        return enabled && !apiKey.isBlank() && !baseUrl.isBlank();
    }

    public String baseUrl() {
        return baseUrl;
    }

    public String apiKey() {
        return apiKey;
    }

    public String model() {
        return model;
    }

    public boolean enabled() {
        return enabled;
    }

    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    public int maxTokens() {
        return maxTokens;
    }
}