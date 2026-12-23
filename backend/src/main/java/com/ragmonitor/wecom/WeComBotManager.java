package com.ragmonitor.wecom;

import com.ragmonitor.config.WeComBotSettings;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 智能机器人生命周期管理：启动时按配置连一次，设置保存后热重载。
 *
 * <p>{@code @Order(20)} 保证在 {@code SettingsService}（先把数据库配置读进内存）之后执行。</p>
 */
@Slf4j
@Component
@Order(20)
public class WeComBotManager implements ApplicationRunner {
    private final WeComBotSettings settings;
    private final WeComGateway gateway;
    private final WeComBotService botService;

    public WeComBotManager(WeComBotSettings settings, WeComGateway gateway, WeComBotService botService) {
        this.settings = settings;
        this.gateway = gateway;
        this.botService = botService;
    }

    @Override
    public void run(ApplicationArguments args) {
        reload();
    }

    public synchronized void reload() {
        if (!settings.enabled()) {
            gateway.stop();
            log.info("[wecom] 智能机器人未启用");
            return;
        }
        if (!settings.configured()) {
            gateway.stop();
            log.warn("[wecom] 智能机器人已启用，但 bot_id / secret / ws_url 不完整，暂不连接");
            return;
        }
        // restart 而不是 start：配置变更时即使正处于重连等待，也能立刻用新凭证重连。
        gateway.restart();
        log.info("[wecom] 智能机器人长连接启动中 bot_id={} 群白名单={}",
                mask(settings.botId()), settings.chatIds().isEmpty() ? "不限制" : settings.chatIds());
    }

    public void reconnect() {
        gateway.restart();
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>(gateway.status());
        result.put("messages", botService.status());
        return result;
    }

    public Map<String, Object> settingsView() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", settings.enabled());
        result.put("configured", settings.configured());
        result.put("bot_id", mask(settings.botId()));
        result.put("has_secret", !settings.secret().isBlank());
        result.put("ws_url", settings.wsUrl());
        result.put("chat_ids", List.copyOf(settings.chatIds()));
        result.put("reply_on_no_match", settings.replyOnNoMatch());
        result.put("reply_on_error", settings.replyOnError());
        result.put("max_concurrent", settings.maxConcurrent());
        result.put("timeout_seconds", settings.timeoutSeconds());
        result.put("placeholder", settings.placeholder());
        return result;
    }

    private static String mask(String value) {
        if (value == null || value.isBlank()) return "";
        return value.length() <= 4 ? "…" : "…" + value.substring(value.length() - 4);
    }
}
