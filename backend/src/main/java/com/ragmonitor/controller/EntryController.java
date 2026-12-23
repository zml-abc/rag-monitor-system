package com.ragmonitor.controller;

import com.ragmonitor.service.EntryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/entry")
public class EntryController {
    private final EntryService entryService;

    public EntryController(EntryService entryService) {
        this.entryService = entryService;
    }

    @PostMapping("/preview")
    public Map<String, Object> preview(@RequestBody Map<String, Object> body) {
        return entryService.preview(String.valueOf(body.getOrDefault("text", "")));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> save(@RequestBody Map<String, Object> body) {
        Map<String, Object> result = entryService.save(String.valueOf(body.getOrDefault("text", "")));
        if (Boolean.FALSE.equals(result.get("ok"))) {
            Map<String, Object> payload = new LinkedHashMap<>(result);
            payload.putIfAbsent("error", result.get("reason"));
            return ResponseEntity.status(HttpStatus.CONFLICT).body(payload);
        }
        return ResponseEntity.ok(result);
    }
}
