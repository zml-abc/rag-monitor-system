package com.ragmonitor.wecom;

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
 * 群会话 ID → 群名 的本地映射表（记事本可编辑的 properties 文件）。
 *
 * <p>企业微信智能机器人回调只提供 {@code chatid}，不提供群名。运维在
 * {@code backend/wecom-chat-names.properties} 里按「chatid=群名」一行一个填写，
 * 前端待处理只显示这里配置的群名。每次查询时按文件修改时间判断是否重读，
 * 保存后无需重启后端。</p>
 */
@Component
public class WeComChatDirectory {
    private final Path file;
    private volatile long lastModified = Long.MIN_VALUE;
    private volatile Map<String, String> cache = Map.of();

    public WeComChatDirectory(@Value("${app.wecom.chat-names-file:wecom-chat-names.properties}") String path) {
        this.file = Paths.get(path);
    }

    public Map<String, String> all() {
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
