package com.ragmonitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ragmonitor.mapper.AskLogMapper;
import com.ragmonitor.model.AskLog;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 问答日志查询。
 */
@Service
public class AskLogService {
    private final AskLogMapper mapper;

    public AskLogService(AskLogMapper mapper) {
        this.mapper = mapper;
    }

    public Map<String, Object> page(int limit, int offset, String mode, Boolean matched,
                                    String keyword, LocalDateTime from, LocalDateTime to) {
        int size = Math.max(1, Math.min(limit, 200));
        int pageNo = Math.max(0, offset) / size + 1;
        LambdaQueryWrapper<AskLog> wrapper = Wrappers.<AskLog>lambdaQuery();
        if (mode != null && !mode.isBlank()) wrapper.eq(AskLog::getMode, mode.trim());
        if (matched != null) wrapper.eq(AskLog::getMatched, matched ? 1 : 0);
        if (keyword != null && !keyword.isBlank()) wrapper.like(AskLog::getQuestion, keyword.trim());
        if (from != null) wrapper.ge(AskLog::getCreatedAt, from);
        if (to != null) wrapper.le(AskLog::getCreatedAt, to);
        wrapper.orderByDesc(AskLog::getId);
        Page<AskLog> page = mapper.selectPage(new Page<>(pageNo, size), wrapper);
        List<Map<String, Object>> items = new ArrayList<>();
        for (AskLog row : page.getRecords()) {
            items.add(view(row));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("total", page.getTotal());
        result.put("items", items);
        return result;
    }

    private Map<String, Object> view(AskLog row) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", row.getId());
        item.put("question", row.getQuestion());
        item.put("answer", row.getAnswer());
        item.put("reply", row.getReply());
        item.put("reply_mode", row.getReplyMode());
        item.put("confidence", row.getConfidence());
        item.put("mode", row.getMode());
        item.put("top_faq_id", row.getTopFaqId());
        item.put("matched", row.getMatched());
        item.put("ticket_id", row.getTicketId());
        item.put("client", row.getClient());
        item.put("created_at", row.getCreatedAt());
        return item;
    }
}
