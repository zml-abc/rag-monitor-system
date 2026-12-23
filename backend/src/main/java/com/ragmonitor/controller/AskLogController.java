package com.ragmonitor.controller;

import com.ragmonitor.service.AskLogService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 问答日志分页查询。
 */
@RestController
@RequestMapping("/api")
public class AskLogController {
    private final AskLogService askLogService;

    public AskLogController(AskLogService askLogService) {
        this.askLogService = askLogService;
    }

    @GetMapping("/ask-logs")
    public Map<String, Object> list(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) Boolean matched,
            @RequestParam(required = false, name = "q") String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to
    ) {
        return askLogService.page(limit, offset, mode, matched, keyword, from, to);
    }
}