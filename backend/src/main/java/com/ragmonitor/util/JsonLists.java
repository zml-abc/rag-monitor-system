package com.ragmonitor.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * 字符串/JSON 数组互转。FAQ 的 aliases、tags、alt_answers 等字段统一以 JSON 数组存储。
 */
public final class JsonLists {
    private JsonLists() {
    }

    /** 把任意值（String、List、null）规整成 JSON 数组字符串；失败时返回 {@code []}。 */
    public static String toJson(ObjectMapper json, Object value) {
        try {
            if (value == null) return "[]";
            if (value instanceof String text) {
                if (text.isBlank()) return "[]";
                try {
                    List<?> parsed = json.readValue(text, new TypeReference<List<Object>>() {});
                    return json.writeValueAsString(parsed);
                } catch (Exception ignored) {
                    return json.writeValueAsString(List.of(text));
                }
            }
            return json.writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
        }
    }

    /** 解析 JSON 数组字符串为字符串列表；非法内容返回空列表。 */
    public static List<String> parse(ObjectMapper json, String value) {
        try {
            if (value == null || value.isBlank()) return List.of();
            List<?> parsed = json.readValue(value, new TypeReference<List<Object>>() {});
            return parsed.stream().map(String::valueOf).toList();
        } catch (Exception e) {
            return List.of();
        }
    }
}