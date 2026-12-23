package com.ragmonitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.mapper.FaqMapper;
import com.ragmonitor.model.Faq;
import com.ragmonitor.util.JsonLists;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 知识条目服务：查询、维护、导入、待复核队列。
 */
@Service
public class FaqService {
    private final FaqMapper mapper;
    private final ObjectMapper json;
    private final KnowledgeIndexService knowledgeIndex;

    public FaqService(FaqMapper mapper, ObjectMapper json, KnowledgeIndexService knowledgeIndex) {
        this.mapper = mapper;
        this.json = json;
        this.knowledgeIndex = knowledgeIndex;
    }

    public Faq get(Long id) {
        return mapper.selectById(id);
    }

    public List<Faq> allForExport() {
        return mapper.selectList(Wrappers.<Faq>lambdaQuery()
                .ne(Faq::getStatus, "deleted")
                .orderByAsc(Faq::getId));
    }

    public Page<Faq> page(int page, int limit, String status, String category, String keyword) {
        LambdaQueryWrapper<Faq> wrapper = Wrappers.<Faq>lambdaQuery()
                .ne(Faq::getStatus, "deleted");
        if (status != null && !status.isBlank()) wrapper.eq(Faq::getStatus, status);
        if (category != null && !category.isBlank()) wrapper.eq(Faq::getCategory, category);
        if (keyword != null && !keyword.isBlank()) {
            wrapper.and(w -> w.like(Faq::getQuestion, keyword)
                    .or().like(Faq::getAnswer, keyword)
                    .or().like(Faq::getAliases, keyword));
        }
        wrapper.orderByDesc(Faq::getSupport).orderByDesc(Faq::getUpdatedAt);
        return mapper.selectPage(new Page<>(Math.max(1, page), Math.max(1, Math.min(limit, 500))), wrapper);
    }

    /** 待复核队列：状态为 needs_review，或已上线但复核日期已到/已过。 */
    public Page<Faq> reviewPage(int page, int limit) {
        String today = LocalDate.now().toString();
        LambdaQueryWrapper<Faq> wrapper = Wrappers.<Faq>lambdaQuery()
                .ne(Faq::getStatus, "deleted")
                .and(w -> w.eq(Faq::getStatus, "needs_review")
                        .or(x -> x.eq(Faq::getStatus, "active")
                                .ne(Faq::getReviewAfter, "")
                                .le(Faq::getReviewAfter, today)))
                .orderByAsc(Faq::getReviewAfter)
                .orderByDesc(Faq::getSupport);
        return mapper.selectPage(new Page<>(Math.max(1, page), Math.max(1, Math.min(limit, 500))), wrapper);
    }

    public List<List<Object>> categories() {
        List<List<Object>> result = new ArrayList<>();
        for (Map<String, Object> row : mapper.categories()) {
            result.add(List.of(String.valueOf(row.get("category")), ((Number) row.get("n")).longValue()));
        }
        return result;
    }

    public Faq create(Map<String, Object> body) {
        Faq faq = new Faq();
        applyBody(faq, body);
        LocalDateTime now = LocalDateTime.now();
        faq.setCreatedAt(now);
        faq.setUpdatedAt(now);
        mapper.insert(faq);
        knowledgeIndex.invalidate();
        return faq;
    }

    public boolean update(Long id, Map<String, Object> body) {
        Faq faq = mapper.selectById(id);
        if (faq == null) return false;
        applyBody(faq, body);
        faq.setUpdatedAt(LocalDateTime.now());
        boolean updated = mapper.updateById(faq) > 0;
        if (updated) knowledgeIndex.invalidate();
        return updated;
    }

    public boolean delete(Long id) {
        Faq faq = mapper.selectById(id);
        if (faq == null) return false;
        faq.setStatus("deleted");
        faq.setUpdatedAt(LocalDateTime.now());
        boolean deleted = mapper.updateById(faq) > 0;
        if (deleted) knowledgeIndex.invalidate();
        return deleted;
    }

    /** 恢复软删除条目；不存在返回 null，未被删除时抛 IllegalArgumentException。 */
    public Faq restore(Long id) {
        Faq faq = mapper.selectById(id);
        if (faq == null) return null;
        if (!"deleted".equals(faq.getStatus())) {
            throw new IllegalArgumentException("条目未被删除，无需恢复");
        }
        faq.setStatus("active");
        faq.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(faq);
        knowledgeIndex.invalidate();
        return faq;
    }

    /** 批量修改状态。action 支持 delete / activate / review。 */
    public int batch(List<Long> ids, String action) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("ids 不能为空");
        }
        List<Long> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            throw new IllegalArgumentException("ids 不能为空");
        }
        if (distinct.size() > 500) {
            throw new IllegalArgumentException("单次最多操作 500 条");
        }
        String status = switch (action == null ? "" : action.trim().toLowerCase(Locale.ROOT)) {
            case "delete", "deleted" -> "deleted";
            case "activate", "active", "online" -> "active";
            case "review", "needs_review" -> "needs_review";
            default -> throw new IllegalArgumentException("不支持的批量动作：" + action);
        };
        int affected = mapper.update(null, Wrappers.<Faq>lambdaUpdate()
                .in(Faq::getId, distinct)
                .set(Faq::getStatus, status)
                .set(Faq::getUpdatedAt, LocalDateTime.now()));
        if (affected > 0) knowledgeIndex.invalidate();
        return affected;
    }

    public Faq findByNorm(String questionNorm) {
        return mapper.selectOne(Wrappers.<Faq>lambdaQuery()
                .eq(Faq::getQuestionNorm, questionNorm)
                .ne(Faq::getStatus, "deleted")
                .last("LIMIT 1"));
    }

    public List<Faq> active() {
        return mapper.selectList(Wrappers.<Faq>lambdaQuery()
                .eq(Faq::getStatus, "active")
                .orderByAsc(Faq::getId));
    }

    public int importSeed(InputStream input) {
        try {
            Map<String, Object> root = json.readValue(input, new TypeReference<>() {});
            List<Map<String, Object>> items = new ArrayList<>();
            Object rawItems = root.get("items");
            if (rawItems instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> cast = (Map<String, Object>) map;
                        items.add(cast);
                    }
                }
            }
            return importItems(items, "seed").inserted();
        } catch (Exception e) {
            throw new IllegalStateException("导入种子知识失败", e);
        }
    }

    /**
     * 批量导入知识条目，字段与种子文件一致（id / standard_question / answer / similar_questions ...）。
     * 已存在同 code 或同规范化问题的条目会跳过。
     */
    @Transactional
    public ImportResult importItems(List<Map<String, Object>> items, String source) {
        String origin = source == null || source.isBlank() ? "import" : source.trim();
        int inserted = 0;
        int skipped = 0;
        for (Map<String, Object> item : items) {
            if (item == null) {
                skipped++;
                continue;
            }
            String code = str(item.get("id"));
            String question = firstNonBlank(str(item.get("standard_question")), str(item.get("question")));
            String answer = str(item.get("answer"));
            if (question.isBlank() || answer.isBlank()) {
                skipped++;
                continue;
            }
            Faq existing = code.isBlank() ? null : mapper.selectOne(Wrappers.<Faq>lambdaQuery()
                    .eq(Faq::getCode, code).last("LIMIT 1"));
            if (existing == null) existing = findByNorm(norm(question));
            if (existing != null) {
                skipped++;
                continue;
            }
            LocalDateTime now = LocalDateTime.now();
            Faq faq = new Faq();
            faq.setCode(code);
            faq.setQuestion(question);
            faq.setAnswer(answer);
            faq.setAliases(jsonList(item.get("similar_questions")));
            faq.setTags(jsonList(item.get("tags")));
            faq.setAltAnswers(jsonList(item.get("alt_answers")));
            faq.setAnswerSource(jsonList(item.get("answer_source")));
            faq.setCategory(firstNonBlank(str(item.get("category")), "通用"));
            faq.setSource(origin);
            faq.setSourceRef(code.isBlank() ? origin : origin + ":" + code);
            faq.setSupport(supportValue(item.get("support")));
            faq.setStatus(firstNonBlank(str(item.get("status")), "active"));
            faq.setOrigin(origin);
            faq.setQuestionNorm(norm(question));
            faq.setConfidence(firstNonBlank(str(item.get("confidence")), "medium"));
            faq.setScope(firstNonBlank(str(item.get("scope")), "未明确"));
            faq.setValidFrom(str(item.get("valid_from")));
            faq.setReviewAfter(str(item.get("review_after")));
            faq.setConflictNote(str(item.get("conflict_note")));
            faq.setCreatedAt(now);
            faq.setUpdatedAt(now);
            mapper.insert(faq);
            inserted++;
        }
        if (inserted > 0) knowledgeIndex.invalidate();
        return new ImportResult(inserted, skipped);
    }

    public Map<String, Object> view(Faq faq) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", faq.getId());
        row.put("code", faq.getCode());
        row.put("question", faq.getQuestion());
        row.put("answer", faq.getAnswer());
        row.put("aliases", parseList(faq.getAliases()));
        row.put("category", faq.getCategory());
        row.put("tags", parseList(faq.getTags()));
        row.put("status", faq.getStatus());
        row.put("confidence", faq.getConfidence());
        row.put("scope", faq.getScope());
        row.put("valid_from", faq.getValidFrom());
        row.put("review_after", faq.getReviewAfter());
        row.put("source_ref", faq.getSourceRef());
        row.put("support", faq.getSupport());
        row.put("conflict_note", faq.getConflictNote());
        row.put("alt_answers", parseList(faq.getAltAnswers()));
        row.put("answer_source", parseList(faq.getAnswerSource()));
        row.put("created_at", faq.getCreatedAt());
        row.put("updated_at", faq.getUpdatedAt());
        return row;
    }

    private void applyBody(Faq faq, Map<String, Object> body) {
        if (body.containsKey("question")) {
            String question = str(body.get("question")).trim();
            faq.setQuestion(question);
            faq.setQuestionNorm(norm(question));
        }
        if (body.containsKey("answer")) faq.setAnswer(str(body.get("answer")).trim());
        if (body.containsKey("similar_questions")) faq.setAliases(jsonList(body.get("similar_questions")));
        else if (body.containsKey("aliases")) faq.setAliases(jsonList(body.get("aliases")));
        if (body.containsKey("category")) faq.setCategory(firstNonBlank(str(body.get("category")), "通用"));
        if (body.containsKey("tags")) faq.setTags(jsonList(body.get("tags")));
        if (body.containsKey("confidence")) faq.setConfidence(firstNonBlank(str(body.get("confidence")), "medium"));
        if (body.containsKey("status")) faq.setStatus(firstNonBlank(str(body.get("status")), "active"));
        if (body.containsKey("scope")) faq.setScope(firstNonBlank(str(body.get("scope")), "未明确"));
        if (body.containsKey("valid_from")) faq.setValidFrom(str(body.get("valid_from")));
        if (body.containsKey("review_after")) faq.setReviewAfter(str(body.get("review_after")));
        if (body.containsKey("source_ref")) faq.setSourceRef(str(body.get("source_ref")));
        if (body.containsKey("support")) faq.setSupport(intValue(body.get("support"), 1));
        if (body.containsKey("conflict_note")) faq.setConflictNote(str(body.get("conflict_note")));
        if (body.containsKey("code")) faq.setCode(str(body.get("code")));
        if (body.containsKey("answer_source")) faq.setAnswerSource(jsonList(body.get("answer_source")));
        if (faq.getAliases() == null) faq.setAliases("[]");
        if (faq.getTags() == null) faq.setTags("[]");
        if (faq.getAltAnswers() == null) faq.setAltAnswers("[]");
        if (faq.getAnswerSource() == null) faq.setAnswerSource("[]");
        if (faq.getCategory() == null) faq.setCategory("通用");
        if (faq.getStatus() == null) faq.setStatus("active");
        if (faq.getConfidence() == null) faq.setConfidence("medium");
        if (faq.getScope() == null) faq.setScope("未明确");
        if (faq.getSource() == null) faq.setSource("manual");
        if (faq.getOrigin() == null) faq.setOrigin("manual");
        if (faq.getSourceRef() == null) faq.setSourceRef("");
        if (faq.getValidFrom() == null) faq.setValidFrom("");
        if (faq.getReviewAfter() == null) faq.setReviewAfter("");
        if (faq.getConflictNote() == null) faq.setConflictNote("");
        if (faq.getSupport() == null) faq.setSupport(1);
    }

    public String jsonList(Object value) {
        return JsonLists.toJson(json, value);
    }

    public List<String> parseList(String value) {
        return JsonLists.parse(json, value);
    }

    public static String norm(String text) {
        if (text == null) return "";
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase();
        return normalized.replaceAll("[\\s，。！？、；：,.!?;:~\\-—_（）()\\[\\]【】\"'“”‘’…·]", "");
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String firstNonBlank(String first, String fallback) {
        return first == null || first.isBlank() ? fallback : first;
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception e) {
            return fallback;
        }
    }

    private static int supportValue(Object value) {
        if (value == null) return 2;
        return intValue(value, 2);
    }

    public record ImportResult(int inserted, int skipped) {
    }
}
