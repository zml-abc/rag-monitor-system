package com.ragmonitor.controller;

import com.ragmonitor.service.AskService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class AskController {
    private final AskService askService;

    public AskController(AskService askService) {
        this.askService = askService;
    }

    @PostMapping("/ask")
    public ResponseEntity<Map<String, Object>> ask(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        String question = String.valueOf(body.getOrDefault("question", "")).trim();
        if (question.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "问题为空"));
        }
        boolean dryRun = Boolean.parseBoolean(String.valueOf(body.getOrDefault("dry_run", false)));
        Map<String, Object> result = askService.ask(
                question,
                String.valueOf(body.getOrDefault("asker", "web")),
                String.valueOf(body.getOrDefault("conversation", "")),
                String.valueOf(body.getOrDefault("channel", "api")),
                request.getRemoteAddr(),
                dryRun
        );
        result.put("ok", true);
        return ResponseEntity.ok(result);
    }
}
