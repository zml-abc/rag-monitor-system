package com.ragmonitor.wecom.archive;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 会话存档游标、消息的本地 MySQL 存储。 */
@Repository
public class WeComArchiveRepository {
    private static final RowMapper<ArchiveMessage> MESSAGE_ROW = (rs, rowNum) -> {
        Timestamp time = rs.getTimestamp("msg_time");
        return new ArchiveMessage(
                rs.getString("msg_id"),
                rs.getLong("seq"),
                rs.getString("room_id"),
                rs.getString("sender_id"),
                rs.getString("msg_type"),
                rs.getString("msg_action"),
                time == null ? null : time.toLocalDateTime(),
                rs.getString("raw_json")
        );
    };

    private final JdbcTemplate jdbc;

    public WeComArchiveRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 读取游标；首次使用时插入 id=1, last_seq=0 的初始行。 */
    public long loadCursor() {
        jdbc.update("INSERT IGNORE INTO wecom_archive_cursor (id, last_seq, updated_at) VALUES (1, 0, ?)",
                Timestamp.valueOf(LocalDateTime.now()));
        Long seq = jdbc.queryForObject("SELECT last_seq FROM wecom_archive_cursor WHERE id = 1", Long.class);
        return seq == null ? 0L : seq;
    }

    /** 读取上一次运行留下的存活时间；空表示本机库还没有进入过文件处理。 */
    public LocalDateTime loadLastAliveAt() {
        loadCursor();
        Timestamp value = jdbc.queryForObject(
                "SELECT last_alive_at FROM wecom_archive_cursor WHERE id = 1", Timestamp.class);
        return value == null ? null : value.toLocalDateTime();
    }

    public void markStarted(LocalDateTime startedAt) {
        loadCursor();
        jdbc.update("UPDATE wecom_archive_cursor SET started_at = ?, updated_at = ? WHERE id = 1",
                Timestamp.valueOf(startedAt), Timestamp.valueOf(startedAt));
    }

    public void touchAlive(LocalDateTime now) {
        loadCursor();
        jdbc.update("UPDATE wecom_archive_cursor SET last_alive_at = ?, updated_at = ? WHERE id = 1",
                Timestamp.valueOf(now), Timestamp.valueOf(now));
    }

    /**
     * 一页消息入库并推进游标。两者在同一事务里，处理失败时不会留下“游标走了但消息没入库”。
     *
     * @return 实际新插入的消息条数（重复 msgid 会被 INSERT IGNORE 跳过）
     */
    @Transactional
    public int savePage(List<ArchiveMessage> messages, long nextSeq) {
        int inserted = 0;
        LocalDateTime now = LocalDateTime.now();
        for (ArchiveMessage m : messages) {
            inserted += jdbc.update("INSERT IGNORE INTO wecom_archive_message "
                            + "(msg_id, seq, room_id, sender_id, msg_type, msg_action, msg_time, raw_json, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    m.msgId(), m.seq(), m.roomId(), m.senderId(), m.msgType(), m.action(),
                    m.msgTime() == null ? null : Timestamp.valueOf(m.msgTime()), m.rawJson(),
                    Timestamp.valueOf(now));
        }
        jdbc.update("INSERT IGNORE INTO wecom_archive_cursor (id, last_seq, updated_at) VALUES (1, 0, ?)",
                Timestamp.valueOf(now));
        jdbc.update("UPDATE wecom_archive_cursor SET last_seq = GREATEST(last_seq, ?), updated_at = ? WHERE id = 1",
                nextSeq, Timestamp.valueOf(now));
        return inserted;
    }

    public List<ArchiveMessage> recent(String roomId, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        if (roomId == null || roomId.isBlank()) {
            return jdbc.query("SELECT msg_id, seq, room_id, sender_id, msg_type, msg_action, msg_time, raw_json "
                    + "FROM wecom_archive_message ORDER BY seq DESC LIMIT ?", MESSAGE_ROW, safeLimit);
        }
        return jdbc.query("SELECT msg_id, seq, room_id, sender_id, msg_type, msg_action, msg_time, raw_json "
                + "FROM wecom_archive_message WHERE room_id = ? ORDER BY seq DESC LIMIT ?",
                MESSAGE_ROW, roomId.trim(), safeLimit);
    }

    /** 还没有生成解析任务的群文件消息（按 seq 升序）。 */
    public List<ArchiveMessage> unprocessedFileMessages(int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        return jdbc.query("SELECT m.msg_id, m.seq, m.room_id, m.sender_id, m.msg_type, m.msg_action, "
                        + "m.msg_time, m.raw_json FROM wecom_archive_message m "
                        + "LEFT JOIN wecom_archive_file_task t ON t.msg_id = m.msg_id "
                        + "WHERE m.msg_type = 'file' AND t.id IS NULL ORDER BY m.seq ASC LIMIT ?",
                MESSAGE_ROW, safeLimit);
    }

    /** 还没有处理过的「补充：…」文本消息（按 seq 升序）。 */
    public List<ArchiveMessage> unprocessedSupplementMessages(int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        return jdbc.query("SELECT m.msg_id, m.seq, m.room_id, m.sender_id, m.msg_type, m.msg_action, "
                        + "m.msg_time, m.raw_json FROM wecom_archive_message m "
                        + "LEFT JOIN wecom_archive_file_supplement s ON s.msg_id = m.msg_id "
                        + "WHERE m.msg_type = 'text' AND m.msg_action = 'send' AND m.room_id <> '' "
                        + "AND (m.raw_json LIKE '%补充%' OR m.raw_json LIKE '%项目代码%' "
                        + "OR m.raw_json LIKE '%项目编码%' OR m.raw_json LIKE '%管理部门%' "
                        + "OR m.raw_json LIKE '%管理人%' OR m.raw_json LIKE '%取得日期%' "
                        + "OR m.raw_json LIKE '%验收日期%' OR m.raw_json LIKE '%存放地点%' "
                        + "OR m.raw_json LIKE '%使用部门%' OR m.raw_json LIKE '%使用人%' "
                        + "OR m.raw_json LIKE '%单位关键字%') "
                        + "AND s.msg_id IS NULL ORDER BY m.seq ASC LIMIT ?",
                MESSAGE_ROW, safeLimit);
    }

    /** 状态接口用的汇总统计。 */
    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("messages", count("SELECT COUNT(*) FROM wecom_archive_message"));
        out.put("groupMessages", count("SELECT COUNT(*) FROM wecom_archive_message WHERE room_id <> ''"));
        out.put("directMessages", count("SELECT COUNT(*) FROM wecom_archive_message WHERE room_id = ''"));
        out.put("distinctGroups", count("SELECT COUNT(DISTINCT room_id) FROM wecom_archive_message WHERE room_id <> ''"));
        out.put("fileMessages", count("SELECT COUNT(*) FROM wecom_archive_message WHERE msg_type = 'file'"));
        out.put("recallMessages", count("SELECT COUNT(*) FROM wecom_archive_message WHERE msg_action = 'recall'"));
        Long maxSeq = jdbc.queryForObject("SELECT COALESCE(MAX(seq), 0) FROM wecom_archive_message", Long.class);
        out.put("maxMessageSeq", maxSeq == null ? 0L : maxSeq);
        Timestamp latest = jdbc.queryForObject("SELECT MAX(created_at) FROM wecom_archive_message", Timestamp.class);
        out.put("lastSavedAt", latest == null ? "" : latest.toLocalDateTime().toString().replace('T', ' '));
        return out;
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0L : n;
    }
}
