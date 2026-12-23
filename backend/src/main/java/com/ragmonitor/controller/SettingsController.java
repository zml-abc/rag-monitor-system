package com.ragmonitor.controller;

import com.ragmonitor.service.SettingsService;
import com.ragmonitor.service.KnowledgeIndexService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class SettingsController {
    private final SettingsService settingsService;
    private final KnowledgeIndexService knowledgeIndex;

    public SettingsController(SettingsService settingsService, KnowledgeIndexService knowledgeIndex) {
        this.settingsService = settingsService;
        this.knowledgeIndex = knowledgeIndex;
    }

    @GetMapping("/settings")
    public Map<String, Object> get() {
        return settingsService.masked();
    }

    @PostMapping("/settings")
    public Map<String, Object> save(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        return settingsService.save(body, token(request));
    }

    @PostMapping("/test-webhook")
    public Map<String, Object> testWebhook() {
        return settingsService.testWebhook();
    }

    @PostMapping("/reload")
    public Map<String, Object> reload() {
        int count = knowledgeIndex.rebuild();
        Map<String, Object> index = new LinkedHashMap<>();
        index.put("faq", count);
        index.put("built_at", knowledgeIndex.builtAt());
        return Map.of("ok", true, "index", index);
    }

    private static String token(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) return header.substring(7).trim();
        return request.getHeader("X-Admin-Token");
    }
}
