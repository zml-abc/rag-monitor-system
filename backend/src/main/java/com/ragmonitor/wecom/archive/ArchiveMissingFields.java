package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 只从 Python 自动表单返回的 missing[] 中筛出“项目参数”缺项。
 *
 * <p>自动表单的 missing[] 还包含行级数据问题（例如“原值缺失（31 项：书名…）”“数量缺失”）。
 * 群内提示只关心项目参数有没有填：取得/验收日期、管理部门、管理人、项目代码、存放地点。
 * 这 5 项与 backend-python/rk_system/pipeline.py 的 project_missing 保持一致。</p>
 */
public final class ArchiveMissingFields {
    private static final Set<String> PROJECT_FIELDS = Set.of(
            "取得/验收日期", "管理部门", "管理人", "项目代码", "存放地点"
    );

    private ArchiveMissingFields() {
    }

    /** 某个来源文件的项目参数缺项（用于多文件分别提示和分别生成）。 */
    public record FileMissing(int index, String label, String name, String displayName,
                              List<String> missing) {
    }

    /** 从 Python 解析结果中读取 file_missing[]；没有时回退读取带 label 的 files[]。 */
    public static List<FileMissing> fileMissing(ObjectMapper json, String resultJson) {
        List<FileMissing> out = new ArrayList<>();
        if (resultJson == null || resultJson.isBlank()) return out;
        try {
            JsonNode root = json.readTree(resultJson);
            JsonNode array = root.path("file_missing");
            if (!array.isArray()) array = root.path("files");
            if (!array.isArray()) return out;
            for (JsonNode item : array) {
                String label = item.path("label").asText("").trim();
                int index = item.path("index").asInt(0);
                if (index <= 0 && label.matches("文件\\s*\\d+")) {
                    try { index = Integer.parseInt(label.replaceAll("\\D", "")); } catch (Exception ignored) { }
                }
                if (index <= 0 && label.isBlank()) continue;
                if (label.isBlank()) label = "文件" + index;
                String name = item.path("name").asText("").trim();
                String displayName = item.path("display_name").asText("").trim();
                if (displayName.isBlank()) {
                    int slash = Math.max(name.lastIndexOf('\\'), name.lastIndexOf('/'));
                    displayName = slash >= 0 ? name.substring(slash + 1) : name;
                }
                List<String> missing = new ArrayList<>();
                JsonNode missingNode = item.path("missing");
                if (missingNode.isArray()) {
                    for (JsonNode value : missingNode) {
                        String field = value.asText("").trim();
                        if (!field.isBlank()) missing.add(field);
                    }
                }
                out.add(new FileMissing(index, label, name, displayName, missing));
            }
        } catch (Exception ignored) {
            // 非法历史结果按没有文件缺项处理
        }
        return out;
    }

    /** 多文件时按「文件1 / 文件2」分别列缺项，并给出可直接复制的回复格式。 */
    public static String formatMultiPrompt(List<FileMissing> files, String unitName) {
        List<FileMissing> pending = new ArrayList<>();
        if (files != null) {
            for (FileMissing file : files) {
                if (file.missing() != null && !file.missing().isEmpty()) pending.add(file);
            }
        }
        if (pending.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        text.append("【入库信息卡资料补充】\n");
        if (unitName != null && !unitName.isBlank()) {
            text.append("单位：").append(unitName.trim()).append("\n");
        }
        text.append("检测到 ").append(pending.size()).append(" 个文件需要补充：\n");
        for (FileMissing file : pending) {
            String label = file.label() == null || file.label().isBlank()
                    ? "文件" + file.index() : file.label();
            text.append("【").append(label).append("】")
                    .append(file.displayName() == null || file.displayName().isBlank()
                            ? file.name() : file.displayName()).append("\n");
            text.append("缺：").append(String.join("、", file.missing())).append("\n");
        }
        text.append("请按格式回复：\n");
        for (FileMissing file : pending) {
            String label = file.label() == null || file.label().isBlank()
                    ? "文件" + file.index() : file.label();
            List<String> examples = new ArrayList<>();
            for (String field : file.missing()) examples.add(field + "=xxx");
            text.append(label).append("：").append(String.join("，", examples)).append("\n");
        }
        return text.toString().trim();
    }

    public static List<String> projectMissing(ObjectMapper json, String missingJson) {
        List<String> out = new ArrayList<>();
        if (missingJson == null || missingJson.isBlank()) return out;
        try {
            return projectMissing(json.readTree(missingJson));
        } catch (Exception e) {
            return out;
        }
    }

    public static List<String> projectMissing(JsonNode missingArray) {
        List<String> out = new ArrayList<>();
        if (missingArray == null || !missingArray.isArray()) return out;
        for (JsonNode item : missingArray) {
            String label = item.asText("");
            // 项目参数缺项在 Python missing[] 里是纯标签；行级缺项会带“（N 项：…）”。
            String base = label.replaceAll("[（(].*$", "").trim();
            if (PROJECT_FIELDS.contains(base)) out.add(base);
        }
        return out;
    }

    /** 按自动表单 missing_text 的格式生成项目参数补充提示。 */
    public static String formatPrompt(List<String> missing, String unitName) {
        if (missing == null || missing.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        text.append("【入库信息卡资料补充】\n");
        if (unitName != null && !unitName.isBlank()) {
            text.append("单位：").append(unitName.trim()).append("\n");
        }
        text.append("请补充以下信息：\n");
        for (int i = 0; i < missing.size(); i++) {
            text.append(i + 1).append(". ").append(missing.get(i)).append("\n");
        }
        text.append(formatReplyInstruction(missing));
        return text.toString();
    }

    /** 让群成员可以直接按固定格式回复，方便机器人自动识别并回填。 */
    public static String formatReplyInstruction(List<String> missing) {
        if (missing == null || missing.isEmpty()) return "";
        List<String> examples = new ArrayList<>();
        for (String field : missing) examples.add(field + "=xxx");
        return "请按「补充：" + String.join("，", examples) + "」的格式回复，谢谢！";
    }
}
