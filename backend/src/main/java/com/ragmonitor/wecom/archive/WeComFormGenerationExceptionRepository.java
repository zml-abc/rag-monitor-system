package com.ragmonitor.wecom.archive;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/** 自动表单生成失败记录，供自动表单工作台「生成异常」列展示。 */
@Repository
public class WeComFormGenerationExceptionRepository {
    public record GenerationException(
            String formTaskId,
            String taskName,
            String source,
            Long fileTaskId,
            String reason,
            LocalDateTime reportedAt,
            LocalDateTime updatedAt,
            LocalDateTime resolvedAt
    ) {
    }

    private static final RowMapper<GenerationException> ROW = (rs, rowNum) -> {
        Timestamp reported = rs.getTimestamp("reported_at");
        Timestamp updated = rs.getTimestamp("updated_at");
        Timestamp resolved = rs.getTimestamp("resolved_at");
        long fileTaskId = rs.getLong("file_task_id");
        Long linkedFileTaskId = rs.wasNull() ? null : fileTaskId;
        return new GenerationException(
                rs.getString("form_task_id"),
                rs.getString("task_name"),
                rs.getString("source"),
                linkedFileTaskId,
                rs.getString("reason"),
                reported == null ? null : reported.toLocalDateTime(),
                updated == null ? null : updated.toLocalDateTime(),
                resolved == null ? null : resolved.toLocalDateTime()
        );
    };

    private final JdbcTemplate jdbc;

    public WeComFormGenerationExceptionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void report(String formTaskId, String taskName, String source, Long fileTaskId, String reason) {
        if (formTaskId == null || formTaskId.isBlank()) return;
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbc.update("INSERT INTO wecom_form_generation_exception "
                        + "(form_task_id, task_name, source, file_task_id, reason, reported_at, updated_at, resolved_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, NULL) "
                        + "ON DUPLICATE KEY UPDATE task_name = VALUES(task_name), source = VALUES(source), "
                        + "file_task_id = VALUES(file_task_id), reason = VALUES(reason), "
                        + "reported_at = VALUES(reported_at), updated_at = VALUES(updated_at), resolved_at = NULL",
                formTaskId.trim(), truncate(taskName, 500), source == null ? "manual" : truncate(source, 30),
                fileTaskId, truncate(reason, 6000), now, now);
    }

    public void resolve(String formTaskId) {
        if (formTaskId == null || formTaskId.isBlank()) return;
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbc.update("UPDATE wecom_form_generation_exception SET resolved_at = ?, updated_at = ? "
                + "WHERE form_task_id = ? AND resolved_at IS NULL", now, now, formTaskId.trim());
    }

    public List<GenerationException> listOpen(int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        return jdbc.query("SELECT form_task_id, task_name, source, file_task_id, reason, reported_at, "
                + "updated_at, resolved_at FROM wecom_form_generation_exception "
                + "WHERE resolved_at IS NULL ORDER BY reported_at DESC, form_task_id DESC LIMIT ?", ROW, safe);
    }

    public long countOpen() {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM wecom_form_generation_exception WHERE resolved_at IS NULL", Long.class);
        return count == null ? 0L : count;
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
