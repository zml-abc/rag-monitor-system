package com.ragmonitor.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.model.Faq;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class ExportService {
    private final FaqService faqService;
    private final ObjectMapper json;

    public ExportService(FaqService faqService, ObjectMapper json) {
        this.faqService = faqService;
        this.json = json;
    }

    public ExportFile export(String format) {
        List<Faq> rows = faqService.allForExport();
        String stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        if ("json".equalsIgnoreCase(format)) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (Faq faq : rows) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", faq.getCode());
                item.put("db_id", faq.getId());
                item.put("standard_question", faq.getQuestion());
                item.put("similar_questions", faqService.parseList(faq.getAliases()));
                item.put("answer", faq.getAnswer());
                item.put("category", faq.getCategory());
                item.put("tags", faqService.parseList(faq.getTags()));
                item.put("status", faq.getStatus());
                item.put("confidence", faq.getConfidence());
                item.put("scope", faq.getScope());
                item.put("valid_from", faq.getValidFrom());
                item.put("review_after", faq.getReviewAfter());
                item.put("source_ref", faq.getSourceRef());
                item.put("support", faq.getSupport());
                item.put("alt_answers", faqService.parseList(faq.getAltAnswers()));
                item.put("answer_source", faqService.parseList(faq.getAnswerSource()));
                item.put("conflict_note", faq.getConflictNote());
                item.put("created_at", faq.getCreatedAt());
                item.put("updated_at", faq.getUpdatedAt());
                items.add(item);
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("meta", Map.of(
                    "name", "项目部 RAG 知识库",
                    "exported_at", LocalDate.now().toString(),
                    "total", items.size(),
                    "format", "ragkb-faq-v1"
            ));
            payload.put("items", items);
            try {
                return new ExportFile(
                        "faq-export-" + stamp + ".json",
                        "application/json; charset=utf-8",
                        json.writerWithDefaultPrettyPrinter().writeValueAsBytes(payload)
                );
            } catch (Exception e) {
                throw new IllegalStateException("导出 JSON 失败", e);
            }
        }

        StringBuilder csv = new StringBuilder("\ufeff");
        csv.append("编号,标准问题,相似问法,标准回答,分类,标签,状态,置信度,适用范围,生效日期,复核日期,依据/出处,支持度,备注\r\n");
        for (Faq faq : rows) {
            csv.append(cell(faq.getCode())).append(',')
                    .append(cell(faq.getQuestion())).append(',')
                    .append(cell(String.join("；", faqService.parseList(faq.getAliases())))).append(',')
                    .append(cell(faq.getAnswer())).append(',')
                    .append(cell(faq.getCategory())).append(',')
                    .append(cell(String.join("；", faqService.parseList(faq.getTags())))).append(',')
                    .append(cell(faq.getStatus())).append(',')
                    .append(cell(faq.getConfidence())).append(',')
                    .append(cell(faq.getScope())).append(',')
                    .append(cell(faq.getValidFrom())).append(',')
                    .append(cell(faq.getReviewAfter())).append(',')
                    .append(cell(faq.getSourceRef())).append(',')
                    .append(faq.getSupport() == null ? 0 : faq.getSupport()).append(',')
                    .append(cell(faq.getConflictNote())).append("\r\n");
        }
        return new ExportFile(
                "faq-export-" + stamp + ".csv",
                "text/csv; charset=utf-8",
                csv.toString().getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String cell(String value) {
        String text = value == null ? "" : value;
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    public record ExportFile(String filename, String contentType, byte[] content) {
    }
}
