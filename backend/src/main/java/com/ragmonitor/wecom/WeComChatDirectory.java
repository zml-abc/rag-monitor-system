package com.ragmonitor.wecom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 群会话 ID → 群名 映射表。
 *
 * <p>企业微信智能机器人回调只提供 {@code chatid}，不提供群名。运维在
 * 项目根目录 {@code .env} 的 {@code WECOM_CHAT_NAMES_JSON} 里按
 * {@code {"chatid":"群名"}} 填写，前端待处理只显示这里配置的群名。
 * 旧版 {@code wecom-chat-names.properties} 文件仍作为兼容回退。</p>
 */
@Slf4j
@Component
public class WeComChatDirectory {
    private final Path file;
    private final Map<String, String> envCache;
    private volatile long lastModified = Long.MIN_VALUE;
    private volatile Map<String, String> cache = Map.of();

    public WeComChatDirectory(@Value("${app.wecom.chat-names-file:wecom-chat-names.properties}") String path,
                              @Value("${app.wecom.chat-names-json:}") String namesJson,
                              ObjectMapper objectMapper) {
        this.file = Paths.get(path);
        this.envCache = parseEnv(namesJson, objectMapper);
    }

    private static Map<String, String> parseEnv(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            JsonNode node = objectMapper.readTree(repairLatin1Utf8(json));
            if (node == null || !node.isObject()) return Map.of();
            Map<String, String> map = new LinkedHashMap<>();
            node.fields().forEachRemaining(entry -> {
                if (!entry.getValue().isTextual()) return;
                String key = entry.getKey().trim();
                String value = entry.getValue().asText().trim();
                if (!key.isEmpty() && !value.isEmpty()) map.put(key, value);
            });
            return Map.copyOf(map);
        } catch (Exception e) {
            log.warn("WECOM_CHAT_NAMES_JSON 解析失败：{}", e.getMessage());
            return Map.of();
        }
    }

    /** .env 由 Spring 按 ISO-8859-1 读取，中文值需按 UTF-8 还原一次。 */
    private static String repairLatin1Utf8(String value) {
        if (value == null || value.isEmpty()) return "";
        boolean hasLatin1High = value.chars().anyMatch(c -> c >= 0x80 && c <= 0xFF);
        if (!hasLatin1High) return value;
        String decoded = new String(value.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
        return decoded.indexOf('\uFFFD') >= 0 ? value : decoded;
    }

    public Map<String, String> all() {
        if (!envCache.isEmpty()) return envCache;
        try {
            if (!Files.isRegularFile(file)) return Map.of();
            long modified = Files.getLastModifiedTime(file).toMillis();
            if (modified != lastModified) {
                Map<String, String> map = new LinkedHashMap<>();
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String text = line.strip();
                    if (text.startsWith("\uFEFF")) text = text.substring(1).strip();
                    if (text.isEmpty() || text.startsWith("#")) continue;
                    int eq = text.indexOf('=');
                    if (eq <= 0) continue;
                    String key = text.substring(0, eq).strip();
                    String value = text.substring(eq + 1).strip();
                    if (!key.isEmpty() && !value.isEmpty()) map.put(key, value);
                }
                cache = Map.copyOf(map);
                lastModified = modified;
            }
            return cache;
        } catch (IOException e) {
            // 文件一时读不到（被记事本占用等）就退回上一次的映射，不影响待处理列表。
            return cache;
        }
    }

    public String nameOf(String chatId) {
        if (chatId == null || chatId.isBlank()) return "";
        return all().getOrDefault(chatId.trim(), "");
    }

    public Path file() {
        return file;
    }
}
