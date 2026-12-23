package com.ragmonitor.controller;

import com.ragmonitor.wecom.archive.ArchiveFileTask;
import com.ragmonitor.wecom.archive.WeComArchiveFileRepository;
import com.ragmonitor.wecom.archive.WeComFormGenerationExceptionRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 自动表单工作台「生成异常」列的数据接口。 */
@RestController
@RequestMapping("/api/wecom/archive/generation-exceptions")
public class WeComGenerationExceptionController {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WeComFormGenerationExceptionRepository repository;
    private final WeComArchiveFileRepository fileRepository;

    public WeComGenerationExceptionController(WeComFormGenerationExceptionRepository repository,
                                               WeComArchiveFileRepository fileRepository) {
        this.repository = repository;
        this.fileRepository = fileRepository;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(defaultValue = "50") int limit) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (WeComFormGenerationExceptionRepository.GenerationException row : repository.listOpen(limit)) {
            ArchiveFileTask task = row.fileTaskId() == null
                    ? fileRepository.findByFormTaskId(row.formTaskId())
                    : fileRepository.findById(row.fileTaskId());
            if (task == null) task = fileRepository.findByFormTaskId(row.formTaskId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("formTaskId", row.formTaskId());
            item.put("taskName", task != null && row.taskName().isBlank()
                    ? task.groupName() + "-" + stripExt(task.fileName()) : row.taskName());
            item.put("reason", row.reason() == null ? "" : row.reason());
            item.put("source", row.source());
            item.put("fileTaskId", task == null ? row.fileTaskId() : task.id());
            String groupName = task == null ? "" : task.groupName();
            String senderName = task == null ? "" : task.senderName();
            item.put("groupName", groupName);
            item.put("senderName", senderName);
            item.put("fileName", task == null ? "" : task.fileName());
            String sourceLabel;
            if (task == null) {
                sourceLabel = "手动上传任务";
            } else if (!groupName.isBlank() && !senderName.isBlank()) {
                sourceLabel = "根据" + groupName + "内" + senderName + "提供文件生成";
            } else if (!groupName.isBlank()) {
                sourceLabel = "来自" + groupName + "的群文件";
            } else if (!senderName.isBlank()) {
                sourceLabel = "由" + senderName + "发送的文件";
            } else {
                sourceLabel = "自动表单生成";
            }
            item.put("sourceLabel", sourceLabel);
            item.put("reportedAt", row.reportedAt() == null ? "" : row.reportedAt().format(TIME));
            items.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("count", items.size());
        result.put("exceptions", items);
        return result;
    }

    @PostMapping("/report")
    public Map<String, Object> report(@RequestBody Map<String, Object> body) {
        String formTaskId = text(body.get("formTaskId"));
        if (formTaskId.isBlank()) {
            return Map.of("ok", false, "error", "formTaskId 不能为空");
        }
        String reason = text(body.get("reason"));
        String taskName = text(body.get("taskName"));
        ArchiveFileTask task = fileRepository.findByFormTaskId(formTaskId);
        if (task != null) {
            if (taskName.isBlank()) taskName = task.groupName() + "-" + stripExt(task.fileName());
            repository.report(formTaskId, taskName, "archive", task.id(), reason);
        } else {
            repository.report(formTaskId, taskName, "manual", null, reason);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("count", repository.countOpen());
        return result;
    }

    @PostMapping("/resolve")
    public Map<String, Object> resolve(@RequestBody Map<String, Object> body) {
        String formTaskId = text(body.get("formTaskId"));
        if (!formTaskId.isBlank()) repository.resolve(formTaskId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("count", repository.countOpen());
        return result;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String stripExt(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
