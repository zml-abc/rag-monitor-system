package com.ragmonitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.auth.AuthService;
import com.ragmonitor.config.LlmSettings;
import com.ragmonitor.config.WeComBotSettings;
import com.ragmonitor.config.WeComNotifySettings;
import com.ragmonitor.mapper.AppSettingMapper;
import com.ragmonitor.model.AppSetting;
import com.ragmonitor.wecom.WeComBotManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 运行设置：读取/保存 LLM、企微与管理员配置。
 *
 * <p>启动完成时会用数据库中的配置初始化 {@link LlmSettings}、{@link WeComBotSettings} 和
 * {@link WeComNotifySettings}；保存设置后立即刷新，因此修改 API Key、模型、超时、
 * 智能机器人凭证等无需重启服务（智能机器人长连接会按新配置重连）。</p>
 */
@Service
@Order(10)
public class SettingsService implements ApplicationRunner {
    private final AppSettingMapper mapper;
    private final AuthService authService;
    private final LlmSettings llmSettings;
    private final WeComBotSettings botSettings;
    private final WeComNotifySettings notifySettings;
    private final WeComBotManager botManager;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    @Value("${app.llm.base-url}") private String defaultBaseUrl;
    @Value("${app.llm.api-key:}") private String defaultApiKey;
    @Value("${app.llm.model}") private String defaultModel;
    @Value("${app.llm.enabled:true}") private boolean defaultLlmEnabled;
    @Value("${app.llm.timeout-seconds:20}") private int defaultTimeout;
    @Value("${app.wecom.public-url:}") private String defaultPublicUrl;

    public SettingsService(AppSettingMapper mapper, AuthService authService, LlmSettings llmSettings,
                           WeComBotSettings botSettings, WeComNotifySettings notifySettings,
                           WeComBotManager botManager, ObjectMapper json) {
        this.mapper = mapper;
        this.authService = authService;
        this.llmSettings = llmSettings;
        this.botSettings = botSettings;
        this.notifySettings = notifySettings;
        this.botManager = botManager;
        this.json = json;
    }

    @Override
    public void run(ApplicationArguments args) {
        refreshLlmSettings();
        refreshWeComSettings();
    }

    /** 读取数据库配置并刷新运行时 LLM 参数。 */
    public void refreshLlmSettings() {
        Map<String, String> values = load();
        llmSettings.apply(
                values.getOrDefault("llm.base_url", defaultBaseUrl),
                values.getOrDefault("llm.api_key", defaultApiKey),
                values.getOrDefault("llm.model", defaultModel),
                bool(values.getOrDefault("llm.enabled", String.valueOf(defaultLlmEnabled)), defaultLlmEnabled),
                intValue(values.getOrDefault("llm.timeout_seconds", String.valueOf(defaultTimeout)), defaultTimeout)
        );
    }

    /** 读取数据库配置并刷新企微推送与智能机器人参数。 */
    public void refreshWeComSettings() {
        Map<String, String> values = load();
        notifySettings.refresh(
                values.getOrDefault("wecom.webhook_url", notifySettings.defaultWebhookUrl()),
                bool(values.getOrDefault("wecom.notify_on_fallback",
                        String.valueOf(notifySettings.defaultNotifyOnFallback())),
                        notifySettings.defaultNotifyOnFallback())
        );
        botSettings.refresh(values);
    }

    public Map<String, Object> masked() {
        Map<String, String> values = load();
        String webhook = notifySettings.webhookUrl();

        Map<String, Object> llm = new LinkedHashMap<>();
        llm.put("active", llmSettings.available());
        llm.put("enabled", llmSettings.enabled());
        llm.put("model", llmSettings.model());
        llm.put("base_url", llmSettings.baseUrl());
        llm.put("has_key", !llmSettings.apiKey().isBlank());
        llm.put("timeout_seconds", llmSettings.timeoutSeconds());

        Map<String, Object> wecom = new LinkedHashMap<>();
        wecom.put("configured", webhook != null && !webhook.isBlank());
        wecom.put("webhook_hint", maskWebhook(webhook));
        wecom.put("notify_on_fallback", notifySettings.notifyOnFallback());
        // 前端旧设置页用 callback_configured 判断“能不能接收群消息”，智能机器人长连接同样算已配置。
        wecom.put("callback_configured", botSettings.configured()
                || !values.getOrDefault("wecom.encoding_aes_key", "").isBlank());
        wecom.put("public_url", values.getOrDefault("wecom.public_url", defaultPublicUrl));
        wecom.put("mention_mobiles", List.of());
        wecom.put("token", "");
        wecom.put("encoding_aes_key", "");
        wecom.put("corp_id", "");
        wecom.put("aibot", botManager.settingsView());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("llm", llm);
        result.put("wecom", wecom);
        result.put("admin", Map.of("password_is_default", authService.isDefaultPassword()));
        return result;
    }

    public Map<String, Object> save(Map<String, Object> body, String currentToken) {
        boolean aibotChanged = false;
        Object llmObject = body.get("llm");
        if (llmObject instanceof Map<?, ?> llm) {
            putIfPresent(llm, "api_key", "llm.api_key", true);
            putIfPresent(llm, "model", "llm.model", false);
            putIfPresent(llm, "base_url", "llm.base_url", false);
            putIfPresent(llm, "enabled", "llm.enabled", false);
            putIfPresent(llm, "timeout_seconds", "llm.timeout_seconds", false);
        }
        Object wecomObject = body.get("wecom");
        if (wecomObject instanceof Map<?, ?> wecom) {
            putIfPresent(wecom, "webhook_url", "wecom.webhook_url", true);
            putIfPresent(wecom, "public_url", "wecom.public_url", false);
            putIfPresent(wecom, "notify_on_fallback", "wecom.notify_on_fallback", false);
            putIfPresent(wecom, "corp_id", "wecom.corp_id", false);
            putIfPresent(wecom, "token", "wecom.token", true);
            putIfPresent(wecom, "encoding_aes_key", "wecom.encoding_aes_key", true);
            Object aibotObject = wecom.get("aibot");
            if (aibotObject instanceof Map<?, ?> aibot) {
                aibotChanged = true;
                putIfPresent(aibot, "bot_id", "wecom.aibot.bot_id", false);
                putIfPresent(aibot, "secret", "wecom.aibot.secret", true);
                putIfPresent(aibot, "ws_url", "wecom.aibot.ws_url", true);
                putIfPresent(aibot, "chat_ids", "wecom.aibot.chat_ids", false);
                putIfPresent(aibot, "enabled", "wecom.aibot.enabled", false);
                putIfPresent(aibot, "reply_on_no_match", "wecom.aibot.reply_on_no_match", false);
                putIfPresent(aibot, "reply_on_error", "wecom.aibot.reply_on_error", false);
                putIfPresent(aibot, "max_concurrent", "wecom.aibot.max_concurrent", false);
                putIfPresent(aibot, "timeout_seconds", "wecom.aibot.timeout_seconds", false);
                putIfPresent(aibot, "placeholder", "wecom.aibot.placeholder", false);
            }
        }
        Object adminObject = body.get("admin");
        if (adminObject instanceof Map<?, ?> admin) {
            Object password = admin.get("password");
            if (password != null && !String.valueOf(password).isBlank()) {
                authService.changePassword(String.valueOf(password), currentToken);
            }
        }
        refreshLlmSettings();
        refreshWeComSettings();
        // 只有智能机器人相关配置变了才重连，避免改模型参数时把群连接断开一下。
        if (aibotChanged) botManager.reload();
        return Map.of("ok", true, "settings", masked());
    }

    public Map<String, Object> testWebhook() {
        String webhook = notifySettings.webhookUrl();
        if (webhook == null || webhook.isBlank()) {
            return Map.of("ok", false, "errcode", "", "errmsg", "未配置 webhook 地址", "hint", "");
        }
        try {
            Map<String, Object> body = Map.of(
                    "msgtype", "text",
                    "text", Map.of("content", "【项目部资产知识库】连通性测试：看到这条说明机器人已接入本群。")
            );
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(webhook))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            Map<String, Object> result = json.readValue(response.body(), Map.class);
            int errcode = result.get("errcode") instanceof Number number ? number.intValue() : -1;
            return Map.of(
                    "ok", errcode == 0,
                    "errcode", errcode,
                    "errmsg", String.valueOf(result.getOrDefault("errmsg", "")),
                    "hint", webhookHint(errcode)
            );
        } catch (Exception e) {
            return Map.of("ok", false, "errmsg", "网络异常：" + e.getMessage(), "hint", "");
        }
    }

    private Map<String, String> load() {
        Map<String, String> values = new HashMap<>();
        for (AppSetting setting : mapper.selectList(Wrappers.<AppSetting>lambdaQuery())) {
            values.put(setting.getSettingKey(), setting.getSettingValue());
        }
        return values;
    }

    private void putIfPresent(Map<?, ?> source, String key, String settingKey, boolean keepWhenBlank) {
        Object value = source.get(key);
        if (value == null) return;
        String text = String.valueOf(value).trim();
        if (keepWhenBlank && text.isBlank()) return;
        AppSetting existing = mapper.selectById(settingKey);
        if (existing == null) {
            AppSetting setting = new AppSetting();
            setting.setSettingKey(settingKey);
            setting.setSettingValue(text);
            setting.setUpdatedAt(LocalDateTime.now());
            mapper.insert(setting);
        } else {
            existing.setSettingValue(text);
            existing.setUpdatedAt(LocalDateTime.now());
            mapper.updateById(existing);
        }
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
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String maskWebhook(String url) {
        if (url == null || url.isBlank()) return "";
        String key = url.contains("key=") ? url.split("key=", 2)[1].split("&", 2)[0] : "";
        if (key.isBlank()) return "…";
        return "…" + (key.length() > 4 ? key.substring(key.length() - 4) : key);
    }

    private static String webhookHint(int errcode) {
        return switch (errcode) {
            case 93000 -> "webhook 地址无效：机器人可能已被移除，或 key 不完整。请在群设置里重新复制机器人 webhook。";
            case 45009 -> "调用太频繁，稍等一分钟再试。";
            case 40058 -> "请求格式不对，检查消息内容是否超长。";
            default -> "";
        };
    }
}
