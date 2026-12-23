package com.ragmonitor.controller;

import com.ragmonitor.service.TicketService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class TicketController {
    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @GetMapping("/tickets")
    public Map<String, Object> list(
            @RequestParam(required = false, defaultValue = "open") String status,
            @RequestParam(defaultValue = "100") int limit
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("items", ticketService.list(status, limit));
        return result;
    }

    @GetMapping("/tickets/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable Long id) {
        Map<String, Object> ticket = ticketService.detail(id);
        if (ticket == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "工单不存在"));
        }
        return ResponseEntity.ok(Map.of("ok", true, "item", ticket));
    }

    @PostMapping("/tickets/{id}/resolve")
    public ResponseEntity<Map<String, Object>> resolve(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String answer = String.valueOf(body.getOrDefault("answer", "")).trim();
        boolean createFaq = Boolean.parseBoolean(String.valueOf(body.getOrDefault("create_faq", false)));
        if (createFaq && answer.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "沉淀为知识条目必须填写标准答复"));
        }
        Map<String, Object> result = ticketService.resolve(
                id, answer, createFaq,
                String.valueOf(body.getOrDefault("category", "通用")),
                String.valueOf(body.getOrDefault("scope", "未明确")),
                String.valueOf(body.getOrDefault("answerer", "项目组"))
        );
        if (result == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "工单不存在"));
        }
        if (Boolean.FALSE.equals(result.get("ok"))) {
            return ResponseEntity.badRequest().body(result);
        }
        return ResponseEntity.ok(result);
    }
}
