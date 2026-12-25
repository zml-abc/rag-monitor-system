package com.ragmonitor.wecom.archive;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析群成员按「补充：字段=内容」或直接「字段=内容」回复的补充信息。
 *
 * <p>支持一行或多行、逗号/分号分隔、中文冒号或等号。若当前只有一个缺项，
 * 也兼容「补充：4403」这种只填值的写法。</p>
 */
public final class ArchiveSupplementParser {
    private static final Pattern SUPPLEMENT = Pattern.compile(
            "(?m)^\\s*(?:@\\S+\\s*)*补充\\s*[:：]\\s*([\\s\\S]*)$");
    private static final Pattern NUMBERING = Pattern.compile("^\\d{1,2}\\s*[.、)）]\\s*");
    private static final Pattern FILE_LINE = Pattern.compile(
            "^\\s*文件\\s*(\\d{1,2})\\s*[：:]?\\s*(.*)$");
    /** 前一个字段的值和「文件2」粘在一起时，从文件标记处切开。只在后面紧跟字段名时切开，避免误伤「文件2室」这类地点。 */
    private static final Pattern INLINE_FILE_MARKER = Pattern.compile(
            "(?<=\\S)[ \\t]*(文件\\s*\\d{1,2}\\s*[：:]?\\s*)(?="
                    + "取得\\s*/?\\s*验收日期|取得验收日期|取得日期|验收日期|日期|"
                    + "管理部门|部门|管理人|管理员|项目代码|项目编码|"
                    + "存放地点|地点|存放位置|使用部门|使用人|单位关键字|单位名称|单位)");

    private ArchiveSupplementParser() {
    }

    public record Result(Map<String, String> fields, List<String> errors) {
        public boolean hasFields() {
            return fields != null && !fields.isEmpty();
        }
    }

    public record MultiResult(Map<Integer, Map<String, String>> fileFields, List<String> errors) {
        public boolean hasFields() {
            return fileFields != null && fileFields.values().stream().anyMatch(f -> !f.isEmpty());
        }

        public Map<String, String> flattenedFields() {
            Map<String, String> out = new LinkedHashMap<>();
            if (fileFields != null) {
                for (Map<String, String> fields : fileFields.values()) out.putAll(fields);
            }
            return out;
        }
    }

    public static Result parse(String content, List<String> missingFields) {
        Map<String, String> fields = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        if (content == null || content.isBlank()) {
            errors.add("补充内容为空");
            return new Result(fields, errors);
        }
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n').trim();
        Matcher match = SUPPLEMENT.matcher(normalized);
        boolean explicitSupplement = match.find();
        String body = explicitSupplement
                ? match.group(1).trim()
                : replyAfterQuote(normalized).trim();
        if (body.isBlank()) {
            errors.add("补充内容为空");
            return new Result(fields, errors);
        }
        return parseFieldsBody(body, missingFields, explicitSupplement);
    }

    private static Result parseFieldsBody(String body, List<String> missingFields,
                                          boolean explicitSupplement) {
        Map<String, String> fields = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        for (String segment : body.split("[，,；;\\n]+")) {
            String part = NUMBERING.matcher(segment.trim()).replaceFirst("").trim();
            if (part.isBlank()) continue;

            int separator = firstSeparator(part);
            String keyLabel = separator < 0 ? "" : part.substring(0, separator).trim();
            String value = separator < 0 ? part : part.substring(separator + 1).trim();
            String key = separator < 0 ? null : keyForLabel(keyLabel);
            if (separator >= 0 && key == null) {
                errors.add("未识别字段「" + keyLabel + "」");
                continue;
            }
            if (key == null && !explicitSupplement && separator < 0) {
                // 没有“补充：”前缀时，只接受“字段=内容”，不猜一段普通文字对应哪个缺项。
                continue;
            }
            if (key == null && explicitSupplement && missingFields != null && missingFields.size() == 1) {
                key = keyForLabel(missingFields.get(0));
                value = part;
            }
            if (key == null) {
                errors.add("请按「字段=内容」格式填写：" + part);
                continue;
            }
            value = cleanValue(value);
            if (value.isBlank()) {
                errors.add("「" + (keyLabel.isBlank() ? key : keyLabel) + "」内容为空");
                continue;
            }
            if ("date".equals(key)) {
                String normalizedDate = normalizeDate(value);
                if (normalizedDate == null) {
                    errors.add("取得/验收日期格式应如 2026-01-09 或 2026年1月9日");
                    continue;
                }
                value = normalizedDate;
            }
            fields.put(key, value);
        }
        if (fields.isEmpty() && errors.isEmpty()) errors.add("没有识别到补充字段");
        return new Result(fields, errors);
    }

    /** 解析「文件1：字段=值，字段=值」多文件回复；也兼容每个文件分多行写。 */
    public static MultiResult parseMultiFile(String content) {
        Map<Integer, Map<String, String>> fileFields = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        if (content == null || content.isBlank()) return new MultiResult(fileFields, errors);
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n').trim();
        String body = separateInlineFileMarkers(replyAfterQuote(normalized).trim());
        Integer currentIndex = null;
        StringBuilder currentBody = new StringBuilder();
        java.util.function.BiConsumer<Integer, String> flush = (index, text) -> {
            if (index == null) return;
            if (text.trim().isEmpty()) {
                errors.add("文件" + index + "：没有填写补充内容");
                return;
            }
            Result parsed = parseFieldsBody(text.trim(), null, false);
            if (parsed.hasFields()) {
                fileFields.computeIfAbsent(index, k -> new LinkedHashMap<>()).putAll(parsed.fields());
            }
            for (String error : parsed.errors()) errors.add("文件" + index + "：" + error);
        };
        for (String line : body.split("\\n")) {
            Matcher match = FILE_LINE.matcher(line);
            if (match.matches()) {
                flush.accept(currentIndex, currentBody.toString());
                currentIndex = Integer.parseInt(match.group(1));
                currentBody = new StringBuilder(match.group(2) == null ? "" : match.group(2));
            } else if (currentIndex != null && !line.trim().isEmpty()) {
                if (currentBody.length() > 0) currentBody.append("\n");
                currentBody.append(line.trim());
            }
        }
        flush.accept(currentIndex, currentBody.toString());
        return new MultiResult(fileFields, errors);
    }

    public static boolean hasFileSections(String content) {
        if (content == null || content.isBlank()) return false;
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        String body = separateInlineFileMarkers(replyAfterQuote(normalized.trim()));
        for (String line : body.split("\\n")) {
            if (FILE_LINE.matcher(line).matches()) return true;
        }
        return false;
    }

    /** 把「存放地点=4文件2取得/验收日期=…」拆成两行，分别归到文件1和文件2。 */
    static String separateInlineFileMarkers(String body) {
        if (body == null || body.isBlank()) return body == null ? "" : body;
        return INLINE_FILE_MARKER.matcher(body).replaceAll("\n$1");
    }

    /** 引用/回复消息只取分隔线之后的用户回复，避免把被引用的提示文案当成补充内容。 */
    private static String replyAfterQuote(String normalized) {
        if (!normalized.startsWith("这是一条引用/回复消息：")
                && !normalized.startsWith("This is a quote/reply:")) {
            return normalized;
        }
        int index = normalized.lastIndexOf("------");
        if (index >= 0) return normalized.substring(index + 6).trim();
        String[] lines = normalized.split("\\n");
        return lines.length == 0 ? "" : lines[lines.length - 1].trim();
    }

    private static int firstSeparator(String part) {
        int best = -1;
        for (char c : new char[]{'=', '＝', ':', '：'}) {
            int index = part.indexOf(c);
            if (index >= 0 && (best < 0 || index < best)) best = index;
        }
        return best;
    }

    private static String cleanValue(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.length() >= 2) {
            char first = v.charAt(0);
            char last = v.charAt(v.length() - 1);
            if ((first == '"' && last == '"') || (first == '“' && last == '”')
                    || (first == '\'' && last == '\'') || (first == '‘' && last == '’')) {
                v = v.substring(1, v.length() - 1).trim();
            }
        }
        return v;
    }

    private static String keyForLabel(String raw) {
        if (raw == null) return null;
        String label = raw.replaceAll("[\\s\"'“”‘’]", "").replace('／', '/');
        return switch (label) {
            case "单位", "单位关键字", "单位名称", "unit_kw" -> "unit_kw";
            case "项目代码", "项目编码", "project_code" -> "project_code";
            case "取得/验收日期", "取得验收日期", "取得日期", "验收日期", "日期", "date" -> "date";
            case "管理部门", "部门", "dept" -> "dept";
            case "使用部门", "use_dept" -> "use_dept";
            case "管理人", "管理员", "manager" -> "manager";
            case "使用人", "领用人", "使用人姓名", "user" -> "user";
            case "存放地点", "地点", "存放位置", "location" -> "location";
            default -> null;
        };
    }

    /** 将“项目代码/管理部门…”等中文缺项标签映射到自动表单参数 key。 */
    public static String paramKeyForLabel(String raw) {
        return keyForLabel(raw);
    }

    /**
     * 把客户在群里回复的常见日期写法统一成 yyyy-MM-dd。
     *
     * <p>支持：2026-01-09 / 2026-1-9 / 2026/1/9 / 2026.1.9、2026年1月9日 / 2026年1月9号 /
     * 2026年1月9日（周五）、纯数字 20260109、带时间的 2026-01-09 00:00:00 等；
     * 全角数字和标点也会先转成半角。解析失败或日期不存在时返回 null。</p>
     */
    private static String normalizeDate(String value) {
        if (value == null) return null;
        String v = toHalfWidth(value).trim();
        // 去掉末尾常见的星期/括号说明，例如 “2026年1月9日（周五）”。
        v = v.replaceAll("\\s*[(（]\\s*(?:周|星期|礼拜)?[一二三四五六日天0-7]+\\s*[)）]\\s*$", "").trim();
        if (v.isEmpty()) return null;

        // 2026年1月9日 / 2026年1月9号 / 2026年1月9 / 2026 年 1 月 9 日
        Matcher cn = Pattern.compile(
                "^(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*(?:[日号])?(?:\\s*[T\\s]\\s*\\d{1,2}:\\d{2}(?::\\d{2})?)?$")
                .matcher(v);
        if (cn.matches()) return buildDate(cn.group(1), cn.group(2), cn.group(3));

        // 2026-01-09 / 2026-1-9 / 2026/1/9 / 2026.1.9，允许带时间后缀
        Matcher sep = Pattern.compile(
                "^(\\d{4})\\s*[-/.]\\s*(\\d{1,2})\\s*[-/.]\\s*(\\d{1,2})(?:\\s*[T\\s]\\s*\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\.\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?)?$")
                .matcher(v);
        if (sep.matches()) return buildDate(sep.group(1), sep.group(2), sep.group(3));

        // 20260109
        Matcher compact = Pattern.compile("^(\\d{4})(\\d{2})(\\d{2})$").matcher(v);
        if (compact.matches()) return buildDate(compact.group(1), compact.group(2), compact.group(3));

        // 2026 1 9（空格分隔）
        Matcher spaced = Pattern.compile("^(\\d{4})\\s+(\\d{1,2})\\s+(\\d{1,2})$").matcher(v);
        if (spaced.matches()) return buildDate(spaced.group(1), spaced.group(2), spaced.group(3));

        return null;
    }

    private static String buildDate(String year, String month, String day) {
        try {
            // LocalDate.of 会校验月份范围和实际天数（如 2 月 30 日会判为无效）。
            return LocalDate.of(Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day)).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String toHalfWidth(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            if (c == '\u3000') {
                out.append(' ');
            } else if (c >= '\uFF01' && c <= '\uFF5E') {
                out.append((char) (c - 0xFEE0));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
