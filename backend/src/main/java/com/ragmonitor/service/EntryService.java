package com.ragmonitor.service;

import com.ragmonitor.model.Faq;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class EntryService {
    private static final Map<String, String> FIELD_ALIASES = new LinkedHashMap<>();
    private static final Pattern LABEL_LINE = Pattern.compile("^([^：:]{1,24})[：:]\\s*(.*)$");

    static {
        for (String alias : List.of("客户可能怎么问", "可能怎么问", "问法", "问题")) FIELD_ALIASES.put(alias, "question");
        for (String alias : List.of("标准回答", "回答", "答案")) FIELD_ALIASES.put(alias, "answer");
        for (String alias : List.of("适用范围", "范围")) FIELD_ALIASES.put(alias, "scope");
        for (String alias : List.of("分类", "类别", "知识分类")) FIELD_ALIASES.put(alias, "category");
        for (String alias : List.of("依据", "出处", "依据出处", "来源")) FIELD_ALIASES.put(alias, "source");
        for (String alias : List.of("有效期", "需复核时间", "复核时间")) FIELD_ALIASES.put(alias, "valid");
    }

    private final FaqService faqService;

    public EntryService(FaqService faqService) {
        this.faqService = faqService;
    }

    public Map<String, Object> preview(String text) {
        Map<String, String> parsed = parse(text);
        String rawQuestion = parsed.getOrDefault("question", "");
        List<String> variants = new ArrayList<>();
        for (String item : rawQuestion.split("[；;、\\n]")) {
            String value = item.trim();
            if (!value.isBlank()) variants.add(value);
        }
        if (variants.isEmpty()) {
            for (String item : rawQuestion.split("[？?]")) {
                String value = item.trim();
                if (!value.isBlank()) variants.add(value);
            }
        }
        String question = variants.isEmpty() ? "" : variants.get(0);
        String answer = parsed.getOrDefault("answer", "").trim();
        List<String> issues = new ArrayList<>();
        if (question.isBlank()) issues.add("缺少“客户可能怎么问”，至少给 1 种问法");
        if (answer.isBlank()) issues.add("缺少“标准回答”");
        if (!answer.isBlank() && List.of("好的", "收到", "可以", "是的").contains(answer)) {
            issues.add("标准回答过于简单，不能作为知识条目");
        }

        List<Map<String, Object>> duplicates = new ArrayList<>();
        List<Map<String, Object>> similarAnswers = new ArrayList<>();
        List<Map<String, Object>> conflicts = new ArrayList<>();
        if (!question.isBlank()) {
            String norm = FaqService.norm(question);
            for (Faq row : faqService.active()) {
                double score = similarity(norm, row.getQuestionNorm() == null ? FaqService.norm(row.getQuestion()) : row.getQuestionNorm());
                if (score >= 0.75) {
                    duplicates.add(Map.of("id", row.getId(), "code", row.getCode() == null ? "" : row.getCode(), "question", row.getQuestion()));
                    continue;
                }
                double answerScore = similarity(answer, row.getAnswer());
                if (answerScore >= 0.85) {
                    duplicates.add(Map.of("id", row.getId(), "code", row.getCode() == null ? "" : row.getCode(), "question", row.getQuestion(), "same_answer", true));
                    continue;
                }
                if (answerScore >= 0.6) {
                    similarAnswers.add(Map.of(
                            "id", row.getId(),
                            "code", row.getCode() == null ? "" : row.getCode(),
                            "question", row.getQuestion(),
                            "answer", row.getAnswer() == null ? "" : row.getAnswer().substring(0, Math.min(120, row.getAnswer().length())),
                            "answer_score", Math.round(answerScore * 1000.0) / 1000.0,
                            "confidence", confidenceOf(answerScore)
                    ));
                }
                if (score >= 0.45 && !stance(answer).equals(stance(row.getAnswer()))) {
                    conflicts.add(Map.of(
                            "id", row.getId(),
                            "question", row.getQuestion(),
                            "answer", row.getAnswer() == null ? "" : row.getAnswer(),
                            "their_stance", stanceLabel(stance(row.getAnswer())),
                            "my_stance", stanceLabel(stance(answer))
                    ));
                }
            }
        }
        if (!duplicates.isEmpty()) {
            issues.add("与已有条目重复：" + duplicates.get(0).get("question"));
        }
        if (!similarAnswers.isEmpty()) {
            issues.add("答案与已有条目高度相近：" + similarAnswers.get(0).get("question") + "（请确认是否合并）");
        }
        if (!conflicts.isEmpty()) {
            issues.add("与已有条目可能冲突：" + conflicts.get(0).get("question"));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("question", question);
        result.put("similar_questions", variants.size() > 1 ? variants.subList(1, variants.size()) : List.of());
        result.put("answer", answer);
        result.put("category", parsed.getOrDefault("category", "").isBlank() ? guessCategory(question, answer) : parsed.get("category"));
        result.put("scope", parsed.getOrDefault("scope", "未明确").isBlank() ? "未明确" : parsed.get("scope"));
        result.put("valid_from", parsed.getOrDefault("valid", ""));
        result.put("source_ref", parsed.getOrDefault("source", ""));
        result.put("status", issues.isEmpty() ? "active" : "needs_review");
        result.put("confidence", "high");
        result.put("duplicates", duplicates);
        result.put("similar_answers", similarAnswers);
        result.put("conflicts", conflicts);
        result.put("issues", issues);
        result.put("conclusion", issues.isEmpty() ? "可入库" : "需项目组确认后再入库");
        return result;
    }

    public Map<String, Object> save(String text) {
        Map<String, Object> entry = preview(text);
        String status = String.valueOf(entry.get("status"));
        if (!"active".equals(status)) {
            return Map.of("ok", false, "reason", String.join("；", (List<String>) entry.get("issues")), "entry", entry);
        }
        String question = String.valueOf(entry.get("question")).trim();
        Faq existing = faqService.findByNorm(FaqService.norm(question));
        if (existing != null) {
            return Map.of("ok", false, "reason", "问题已存在，请在知识列表里编辑原条目", "entry", entry);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("answer", entry.get("answer"));
        body.put("similar_questions", entry.get("similar_questions"));
        body.put("category", entry.get("category"));
        body.put("scope", entry.get("scope"));
        body.put("valid_from", entry.get("valid_from"));
        body.put("source_ref", entry.get("source_ref"));
        body.put("confidence", "high");
        body.put("status", "active");
        Faq faq = faqService.create(body);
        return Map.of("ok", true, "id", faq.getId(), "entry", entry);
    }

    private Map<String, String> parse(String text) {
        Map<String, String> result = new LinkedHashMap<>();
        String current = null;
        StringBuilder buffer = new StringBuilder();
        for (String raw : (text == null ? "" : text).split("\\R")) {
            String line = raw.trim();
            if (line.isBlank()) continue;
            String clean = line.replaceFirst("^[*\\-\\d.\\s、]+", "").trim();
            Matcher matcher = LABEL_LINE.matcher(clean);
            if (matcher.matches()) {
                String key = FIELD_ALIASES.get(normalizeLabel(matcher.group(1)));
                if (key != null) {
                    if (current != null) result.put(current, buffer.toString().trim());
                    current = key;
                    buffer = new StringBuilder(matcher.group(2).trim());
                    continue;
                }
            }
            if (current != null) {
                if (!buffer.isEmpty()) buffer.append('\n');
                buffer.append(clean);
            }
        }
        if (current != null) result.put(current, buffer.toString().trim());
        return result;
    }

    private static String normalizeLabel(String text) {
        return text.replaceAll("[\\s：:，,。.、/（）()【】\\[\\]]", "");
    }

    private static String guessCategory(String question, String answer) {
        String text = question + " " + answer;
        String[][] rules = {
                {"入库", "入库", "入固", "入库单", "资产录入", "卡片", "批量导入"},
                {"折旧", "折旧", "计提", "摊销", "月结", "对账"},
                {"月报", "月报", "资产负债表", "单户表", "财政", "上报"},
                {"盘点", "盘点", "清查", "盘亏", "盘盈", "标签"},
                {"处置", "处置", "销账", "报废", "核销", "批复"},
                {"调拨", "调拨", "移交", "划转"},
                {"资产分类", "分类", "代码", "科目", "哪一类", "属于哪", "经济分类"},
                {"系统操作", "系统", "登录", "账号", "UKEY", "验证码", "内控", "智慧财政", "导出", "导入"},
                {"报表决算", "决算", "报表", "年报", "资产年报"},
                {"项目流程", "立项", "结项", "合同", "发票", "报账", "绩效", "考勤"},
        };
        for (String[] rule : rules) {
            for (int i = 1; i < rule.length; i++) if (text.contains(rule[i])) return rule[0];
        }
        return "其他";
    }

    private static double similarity(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) return 0;
        if (a.equals(b)) return 1;
        Set<String> ga = grams(a);
        Set<String> gb = grams(b);
        if (ga.isEmpty() || gb.isEmpty()) return 0;
        Set<String> intersection = new HashSet<>(ga);
        intersection.retainAll(gb);
        Set<String> union = new HashSet<>(ga);
        union.addAll(gb);
        return union.isEmpty() ? 0 : (double) intersection.size() / union.size();
    }

    private static String confidenceOf(double score) {
        if (score >= 0.8) return "high";
        if (score >= 0.7) return "medium";
        return "low";
    }

    private static Set<String> grams(String text) {
        Set<String> grams = new HashSet<>();
        for (int i = 0; i + 1 < text.length(); i++) grams.add(text.substring(i, i + 2));
        return grams;
    }

    private static String stance(String text) {
        if (text == null) return "unknown";
        if (text.matches(".*(?:不|没|未|无需|不用|不必|不建议|不予|别|勿)[^，。；、\\n]{0,8}?(?:入固|入固定资产|入资产|入账|纳入固定资产|入库).*")) return "no";
        if (text.matches(".*(?:建议|需要|应当|应该|要|须)[^，。；、\\n]{0,6}?(?:入固|入固定资产|入资产|入账|纳入固定资产).*")) return "yes";
        return "unknown";
    }

    private static String stanceLabel(String stance) {
        return switch (stance) {
            case "yes" -> "建议入固";
            case "no" -> "建议不入固";
            default -> "未明确";
        };
    }
}
