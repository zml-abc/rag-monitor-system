package com.ragmonitor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.config.LlmSettings;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容协议的大模型客户端。
 *
 * <p>配置来自 {@link LlmSettings}，每次调用读取当前值，因此设置页修改后立即生效。</p>
 */
@Service
public class LlmClient {
    private final ObjectMapper json;
    private final LlmSettings settings;
    private final HttpClient http;

    public LlmClient(ObjectMapper json, LlmSettings settings) {
        this.json = json;
        this.settings = settings;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public boolean available() {
        return settings.available();
    }

    public String chat(String system, String user, int maxTokensOverride) {
        return chat(system, user, maxTokensOverride, 0.0);
    }

    /**
     * 与 {@link #chat(String, String, int)} 相同，但可以为这一次调用单独指定采样温度。
     * 门禁与匹配要求稳定，固定 0；回复重组需要一点措辞变化，传入更高的温度。
     */
    public String chat(String system, String user, int maxTokensOverride, double temperature) {
        if (!available()) throw new LlmException("大模型未启用或缺少 API Key", false);
        Duration timeout = Duration.ofSeconds(settings.timeoutSeconds());
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", settings.model());
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", user)
            ));
            payload.put("temperature", Math.max(0.0, Math.min(1.5, temperature)));
            payload.put("max_tokens", maxTokensOverride > 0 ? maxTokensOverride : settings.maxTokens());
            payload.put("stream", false);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(settings.baseUrl().replaceAll("/$", "") + "/chat/completions"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + settings.apiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new LlmException("HTTP " + response.statusCode() + ": " + truncate(response.body()), false);
            }
            JsonNode root = json.readTree(response.body());
            String content = root.path("choices").path(0).path("message").path("content").asText("").trim();
            if (content.isBlank()) throw new LlmException("模型返回空内容", false);
            return content;
        } catch (LlmException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LlmException("模型响应超时（" + timeout.toSeconds() + " 秒）", true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("模型调用被中断", true);
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            boolean timedOut = message != null && message.toLowerCase().contains("timed out");
            throw new LlmException(message, timedOut);
        }
    }

    private static String truncate(String text) {
        if (text == null) return "";
        return text.length() > 300 ? text.substring(0, 300) : text;
    }

    public static class LlmException extends RuntimeException {
        private final boolean timeout;

        public LlmException(String message, boolean timeout) {
            super(message);
            this.timeout = timeout;
        }

        public boolean timeout() {
            return timeout;
        }
    }
}
