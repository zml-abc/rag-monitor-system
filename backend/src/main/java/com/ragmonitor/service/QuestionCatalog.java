package com.ragmonitor.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.model.Faq;
import com.ragmonitor.util.JsonLists;

import java.util.*;

/**
 * 供问答匹配使用的问题清单快照：编号 + 标准问题 + 其他问法。
 */
public class QuestionCatalog {
    public record Entry(String key, Faq faq, List<String> aliases) {}

    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Faq> byKey = new LinkedHashMap<>();
    private final Map<String, Faq> byQuestion = new HashMap<>();
    private final StringBuilder text = new StringBuilder();

    public QuestionCatalog(List<Faq> faqs, ObjectMapper json) {
        Set<String> used = new HashSet<>();
        for (Faq faq : faqs) {
            String code = faq.getCode() == null ? "" : faq.getCode().trim();
            String key = (!code.isBlank() && !used.contains(code)) ? code : "F" + faq.getId();
            used.add(key);
            List<String> aliases = JsonLists.parse(json, faq.getAliases());
            entries.add(new Entry(key, faq, aliases));
            byKey.put(key, faq);
            byQuestion.putIfAbsent(FaqService.norm(faq.getQuestion()), faq);
            for (String alias : aliases) byQuestion.putIfAbsent(FaqService.norm(alias), faq);
            text.append('[').append(key).append("] ").append(faq.getQuestion()).append('\n');
            if (!aliases.isEmpty()) {
                text.append("  其他问法：").append(String.join("；", aliases)).append('\n');
            }
        }
    }

    public String text() {
        return text.toString();
    }

    public int size() {
        return entries.size();
    }

    public Faq lookupKey(String key) {
        return byKey.get(key == null ? "" : key.trim());
    }

    public Faq lookupQuestion(String value) {
        return byQuestion.get(FaqService.norm(value));
    }

    public String keyOf(Faq faq) {
        for (Entry entry : entries) if (entry.faq().getId().equals(faq.getId())) return entry.key();
        return String.valueOf(faq.getId());
    }
}