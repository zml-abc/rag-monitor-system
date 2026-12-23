package com.ragmonitor.service;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 数字提取：用于校验生成回复是否引入了标准答案里没有的金额、期限或日期。
 *
 * <p>只统计“有实际意义”的数字：阿拉伯数字 ≥100 或带小数；中文数字必须带十/百/千/万/亿。
 * 这样“两个条件”“十分重要”之类的普通用词不会被误判成事实。</p>
 */
final class Numbers {
    private static final Pattern ARABIC = Pattern.compile("(?<![0-9A-Za-z])(\\d+(?:\\.\\d+)?)(?![0-9A-Za-z])");
    private static final Pattern ARABIC_MAGNITUDE = Pattern.compile("(?<![0-9A-Za-z])(\\d+(?:\\.\\d+)?)([万亿千])");
    private static final String DIGITS = "零〇一二两三四五六七八九";
    private static final String UNITS = "十百千万亿";

    private Numbers() {
    }

    static Set<String> strictNumbers(String text) {
        Set<String> result = new LinkedHashSet<>();
        if (text == null || text.isBlank()) return result;
        String source = text.replace('０', '0').replace('１', '1').replace('２', '2').replace('３', '3')
                .replace('４', '4').replace('５', '5').replace('６', '6').replace('７', '7')
                .replace('８', '8').replace('９', '9').replace('．', '.');

        Matcher matcher = ARABIC.matcher(source);
        while (matcher.find()) {
            if (matcher.end() < source.length() && "万亿千".indexOf(source.charAt(matcher.end())) >= 0) {
                continue;
            }
            BigDecimal value = new BigDecimal(matcher.group(1));
            if (strict(value)) result.add(canonical(value));
        }

        Matcher magnitude = ARABIC_MAGNITUDE.matcher(source);
        while (magnitude.find()) {
            BigDecimal base = new BigDecimal(magnitude.group(1));
            BigDecimal factor = switch (magnitude.group(2)) {
                case "万" -> BigDecimal.valueOf(10000);
                case "亿" -> BigDecimal.valueOf(100000000);
                default -> BigDecimal.valueOf(1000);
            };
            result.add(canonical(base.multiply(factor)));
        }

        for (int i = 0; i < source.length(); i++) {
            char current = source.charAt(i);
            boolean start = DIGITS.indexOf(current) >= 0
                    || (current == '十' && i + 1 < source.length() && DIGITS.indexOf(source.charAt(i + 1)) >= 0);
            if (!start) continue;
            int end = i;
            while (end < source.length()
                    && (DIGITS.indexOf(source.charAt(end)) >= 0 || UNITS.indexOf(source.charAt(end)) >= 0)) {
                end++;
            }
            String sequence = source.substring(i, end);
            if (sequence.chars().anyMatch(ch -> UNITS.indexOf(ch) >= 0)) {
                BigDecimal value = parseChinese(sequence);
                if (value != null && strict(value)) result.add(canonical(value));
            }
            i = end - 1;
        }
        return result;
    }

    private static boolean strict(BigDecimal value) {
        BigDecimal normalized = value.stripTrailingZeros();
        return normalized.scale() > 0 || normalized.compareTo(BigDecimal.valueOf(100)) >= 0;
    }

    private static String canonical(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static BigDecimal parseChinese(String sequence) {
        long total = 0;
        long section = 0;
        long number = 0;
        for (char ch : sequence.toCharArray()) {
            int digit = digit(ch);
            if (digit >= 0) {
                number = digit;
                continue;
            }
            switch (ch) {
                case '十' -> {
                    if (number == 0) number = 1;
                    section += number * 10;
                    number = 0;
                }
                case '百' -> {
                    if (number == 0) number = 1;
                    section += number * 100;
                    number = 0;
                }
                case '千' -> {
                    if (number == 0) number = 1;
                    section += number * 1000;
                    number = 0;
                }
                case '万' -> {
                    section += number;
                    number = 0;
                    total += section * 10000L;
                    section = 0;
                }
                case '亿' -> {
                    total = (total + section + number) * 100000000L;
                    section = 0;
                    number = 0;
                }
                default -> {
                    return null;
                }
            }
        }
        return BigDecimal.valueOf(total + section + number);
    }

    private static int digit(char ch) {
        return switch (ch) {
            case '零', '〇' -> 0;
            case '一' -> 1;
            case '二', '两' -> 2;
            case '三' -> 3;
            case '四' -> 4;
            case '五' -> 5;
            case '六' -> 6;
            case '七' -> 7;
            case '八' -> 8;
            case '九' -> 9;
            default -> -1;
        };
    }
}
