package com.ragmonitor.wecom.archive;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/** 记录已经处理过的群内补充消息，避免重复识别和重复回复。 */
@Repository
public class WeComArchiveFileSupplementRepository {
    private final JdbcTemplate jdbc;

    public WeComArchiveFileSupplementRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(WeComArchiveFileSupplement supplement) {
        Timestamp ts = Timestamp.valueOf(supplement.createdAt() == null
                ? LocalDateTime.now() : supplement.createdAt());
        jdbc.update("INSERT IGNORE INTO wecom_archive_file_supplement "
                        + "(msg_id, file_task_id, room_id, sender_id, content, parsed_json, status, result_text, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                supplement.msgId(), supplement.fileTaskId(), supplement.roomId(), supplement.senderId(),
                supplement.content(), supplement.parsedJson(), supplement.status(), supplement.resultText(),
                ts, Timestamp.valueOf(LocalDateTime.now()));
    }

    public record WeComArchiveFileSupplement(
            String msgId,
            Long fileTaskId,
            String roomId,
            String senderId,
            String content,
            String parsedJson,
            String status,
            String resultText,
            LocalDateTime createdAt
    ) {
    }
}
