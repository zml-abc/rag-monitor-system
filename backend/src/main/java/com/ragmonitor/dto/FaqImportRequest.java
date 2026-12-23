package com.ragmonitor.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * 知识条目批量导入请求，条目字段与种子文件（seed/faq_curated.json）保持一致。
 */
public record FaqImportRequest(
        @NotEmpty(message = "items 不能为空")
        @Size(max = 1000, message = "单次最多导入 1000 条")
        List<Map<String, Object>> items
) {
}