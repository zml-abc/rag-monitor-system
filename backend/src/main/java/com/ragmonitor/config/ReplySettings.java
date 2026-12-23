package com.ragmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 回复生成配置。
 *
 * <p>命中知识条目后，由模型在“不改变答案内容”的前提下重新组织语言。这里控制
 * 是否启用、采样温度、生成长度，以及是否让模型再复核一次。</p>
 */
@Component
public class ReplySettings {
    private final boolean enabled;
    private final double temperature;
    private final int maxTokens;
    private final int maxChars;
    private final boolean verify;
    private final int maxRetries;

    public ReplySettings(
            @Value("${app.reply.enabled:true}") boolean enabled,
            @Value("${app.reply.temperature:0.25}") double temperature,
            @Value("${app.reply.max-tokens:600}") int maxTokens,
            @Value("${app.reply.max-chars:400}") int maxChars,
            @Value("${app.reply.verify:true}") boolean verify,
            @Value("${app.reply.max-retries:1}") int maxRetries
    ) {
        this.enabled = enabled;
        this.temperature = Math.max(0.0, Math.min(1.0, temperature));
        this.maxTokens = Math.max(100, maxTokens);
        this.maxChars = Math.max(80, maxChars);
        this.verify = verify;
        this.maxRetries = Math.max(0, Math.min(2, maxRetries));
    }

    public boolean enabled() {
        return enabled;
    }

    public double temperature() {
        return temperature;
    }

    public int maxTokens() {
        return maxTokens;
    }

    public int maxChars() {
        return maxChars;
    }

    public boolean verify() {
        return verify;
    }

    public int maxRetries() {
        return maxRetries;
    }
}