package com.ragmonitor.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ragmonitor.dto.FaqBatchRequest;
import com.ragmonitor.dto.FaqImportRequest;
import com.ragmonitor.model.Faq;
import com.ragmonitor.service.ExportService;
import com.ragmonitor.service.FaqService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api")
public class FaqController {
    private final FaqService faqService;
    private final ExportService exportService;

    public FaqController(FaqService faqService, ExportService exportService) {
        this.faqService = faqService;
        this.exportService = exportService;
    }

    @GetMapping("/faq")
    public Map<String, Object> list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            @RequestParam(required = false, name = "q") String keyword
    ) {
        int size = Math.max(1, Math.min(limit, 500));
        int pageNo = Math.max(0, offset) / size + 1;
        Page<Faq> page = faqService.page(pageNo, size, status, category, keyword);
        List<Map<String, Object>> items = page.getRecords().stream().map(faqService::view).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("total", page.getTotal());
        result.put("items", items);
        return result;
    }

    @GetMapping("/faq/export")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "csv") String format) {
        ExportService.ExportFile file = exportService.export(format);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .contentType(MediaType.parseMediaType(file.contentType()))
                .body(file.content());
    }

    @GetMapping("/faq/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable Long id) {
        Faq faq = faqService.get(id);
        if (faq == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "条目不存在"));
        }
        return ResponseEntity.ok(Map.of("ok", true, "item", faqService.view(faq)));
    }

    @GetMapping("/categories")
    public List<List<Object>> categories() {
        return faqService.categories();
    }

    @PostMapping("/faq")
    public ResponseEntity<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        String question = String.valueOf(body.getOrDefault("question", "")).trim();
        String answer = String.valueOf(body.getOrDefault("answer", "")).trim();
        if (question.isBlank() || answer.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "问题和答案不能为空"));
        }
        if (faqService.findByNorm(FaqService.norm(question)) != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("ok", false, "error", "问题已存在"));
        }
        Faq faq = faqService.create(body);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("ok", true, "id", faq.getId()));
    }

    @PutMapping("/faq/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Faq existing = faqService.get(id);
        if (existing == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "条目不存在"));
        }
        if (body.containsKey("question")) {
            String question = String.valueOf(body.get("question")).trim();
            Faq duplicate = faqService.findByNorm(FaqService.norm(question));
            if (duplicate != null && !duplicate.getId().equals(id)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("ok", false, "error", "问题已存在"));
            }
        }
        boolean ok = faqService.update(id, body);
        Faq updated = faqService.get(id);
        return ResponseEntity.ok(Map.of("ok", ok, "item", updated == null ? Map.of() : faqService.view(updated)));
    }

    @DeleteMapping("/faq/{id}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable Long id) {
        if (faqService.get(id) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "条目不存在"));
        }
        return ResponseEntity.ok(Map.of("ok", faqService.delete(id)));
    }

    @PostMapping("/faq/{id}/restore")
    public ResponseEntity<Map<String, Object>> restore(@PathVariable Long id) {
        try {
            Faq faq = faqService.restore(id);
            if (faq == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "条目不存在"));
            }
            return ResponseEntity.ok(Map.of("ok", true, "item", faqService.view(faq)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("ok", false, "error", e.getMessage()));
        }
    }

    @PostMapping("/faq/batch")
    public Map<String, Object> batch(@Valid @RequestBody FaqBatchRequest request) {
        int affected = faqService.batch(request.ids(), request.action());
        return Map.of("ok", true, "affected", affected);
    }

    @PostMapping("/faq/import")
    public Map<String, Object> importItems(@Valid @RequestBody FaqImportRequest request) {
        FaqService.ImportResult result = faqService.importItems(request.items(), "import");
        return Map.of("ok", true, "inserted", result.inserted(), "skipped", result.skipped());
    }

    @GetMapping("/review")
    public Map<String, Object> review(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "100") int limit
    ) {
        Page<Faq> result = faqService.reviewPage(page, limit);
        List<Map<String, Object>> items = result.getRecords().stream().map(faqService::view).toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("total", result.getTotal());
        body.put("items", items);
        return body;
    }
}