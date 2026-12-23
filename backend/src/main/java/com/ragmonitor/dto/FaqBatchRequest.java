package com.ragmonitor.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 知识条目批量操作请求。
 */
public record FaqBatchRequest(
        @NotEmpty(message = "ids 不能为空")
        @Size(max = 500, message = "单次最多操作 500 条")
        List<Long> ids,

        @NotBlank(message = "action 不能为空")
        String action
) {
}