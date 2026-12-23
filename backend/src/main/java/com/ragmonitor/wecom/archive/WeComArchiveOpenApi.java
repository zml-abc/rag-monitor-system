package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragmonitor.config.WeComArchiveSettings;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 会话存档相关的企业微信服务端 HTTP 接口：
 * 群信息、通讯录姓名、open_userid 转明文 userid。
 */
@Component
public class WeComArchiveOpenApi {
    private static final String HOST = "https://qyapi.weixin.qq.com";

    private final WeComArchiveSettings settings;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private volatile String accessToken = "";
    private volatile long tokenExpiresAt;

    public WeComArchiveOpenApi(WeComArchiveSettings settings, ObjectMapper json) {
        this.settings = settings;
        this.json = json;
    }

    public JsonNode groupChat(String roomId) {
        ObjectNode body = json.createObjectNode().put("roomid", roomId);
        return post("/cgi-bin/msgaudit/groupchat/get", body);
    }

    public JsonNode getUser(String userId) {
        return get("/cgi-bin/user/get", Map.of("userid", userId));
    }

    public JsonNode convertOpenUserIds(List<String> openUserIds) {
        ObjectNode body = json.createObjectNode();
        ArrayNode array = body.putArray("open_userid_list");
        for (String id : openUserIds) array.add(id);
        return post("/cgi-bin/batch/openuserid_to_userid", body);
    }

    private JsonNode get(String path, Map<String, String> query) {
        return call("GET", path, query, null);
    }

    private JsonNode post(String path, JsonNode body) {
        return call("POST", path, Map.of(), body);
    }

    private JsonNode call(String method, String path, Map<String, String> query, JsonNode body) {
        for (int attempt = 0; attempt < 2; attempt++) {
            String token = token(attempt > 0);
            StringBuilder url = new StringBuilder(HOST).append(path)
                    .append("?access_token=").append(encode(token));
            for (Map.Entry<String, String> entry : query.entrySet()) {
                url.append('&').append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
            }
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url.toString()))
                        .timeout(Duration.ofSeconds(25));
                if ("POST".equals(method)) {
                    builder.header("Content-Type", "application/json; charset=UTF-8")
                            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8));
                } else {
                    builder.GET();
                }
                HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException("企业微信接口 HTTP " + response.statusCode() + " path=" + path);
                }
                JsonNode root = json.readTree(response.body());
                int errcode = root.path("errcode").asInt(-1);
                if (attempt == 0 && (errcode == 40014 || errcode == 42001 || errcode == 40001)) {
                    accessToken = "";
                    tokenExpiresAt = 0;
                    continue;
                }
                return root;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("企业微信接口请求被中断 path=" + path, e);
            } catch (IllegalStateException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("企业微信接口请求失败 path=" + path + "：" + e.getMessage(), e);
            }
        }
        throw new IllegalStateException("企业微信接口重试后仍失败 path=" + path);
    }

    private synchronized String token(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && !accessToken.isBlank() && now < tokenExpiresAt) return accessToken;
        if (settings.corpId().isBlank() || settings.secret().isBlank()) {
            throw new IllegalStateException("未配置 WECOM_CORP_ID 或 WECOM_ARCHIVE_SECRET");
        }
        String url = HOST + "/cgi-bin/gettoken?corpid=" + encode(settings.corpId())
                + "&corpsecret=" + encode(settings.secret());
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20)).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("gettoken HTTP " + response.statusCode());
            }
            JsonNode root = json.readTree(response.body());
            int errcode = root.path("errcode").asInt(-1);
            if (errcode != 0) {
                throw new IllegalStateException("gettoken errcode=" + errcode + " errmsg=" + root.path("errmsg").asText(""));
            }
            String token = root.path("access_token").asText("");
            if (token.isBlank()) throw new IllegalStateException("gettoken 未返回 access_token");
            long expiresIn = Math.max(60L, root.path("expires_in").asLong(7200L) - 120L);
            accessToken = token;
            tokenExpiresAt = now + expiresIn * 1000L;
            return token;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("gettoken 请求被中断", e);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("gettoken 请求失败：" + e.getMessage(), e);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
