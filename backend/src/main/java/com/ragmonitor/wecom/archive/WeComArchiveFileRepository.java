package com.ragmonitor.wecom.archive;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 群文件解析任务表 wecom_archive_file_task 的读写。 */
@Repository
public class WeComArchiveFileRepository {
    private static final String COLUMNS = "id, msg_id, room_id, group_name, sender_id, sender_name, "
            + "file_name, file_ext, file_size, md5, sdk_file_id, local_path, form_task_id, parse_job_id, "
            + "parse_status, parse_percent, parse_stage, item_count, missing_json, missing_text, result_json, "
            + "parse_error, notify_status, notify_error, notify_text, notify_force, message_time, "
            + "created_at, updated_at";

    private static final RowMapper<ArchiveFileTask> ROW = (rs, rowNum) -> {
        Timestamp created = rs.getTimestamp("created_at");
        Timestamp updated = rs.getTimestamp("updated_at");
        Timestamp messageTime = rs.getTimestamp("message_time");
        return new ArchiveFileTask(
                rs.getLong("id"),
                rs.getString("msg_id"),
                rs.getString("room_id"),
                rs.getString("group_name"),
                rs.getString("sender_id"),
                rs.getString("sender_name"),
                rs.getString("file_name"),
                rs.getString("file_ext"),
                rs.getLong("file_size"),
                rs.getString("md5"),
                rs.getString("sdk_file_id"),
                rs.getString("local_path"),
                rs.getString("form_task_id"),
                rs.getString("parse_job_id"),
                rs.getString("parse_status"),
                rs.getInt("parse_percent"),
                rs.getString("parse_stage"),
                rs.getInt("item_count"),
                rs.getString("missing_json"),
                rs.getString("missing_text"),
                rs.getString("result_json"),
                rs.getString("parse_error"),
                rs.getString("notify_status"),
                rs.getString("notify_error"),
                rs.getString("notify_text"),
                rs.getBoolean("notify_force"),
                messageTime == null ? null : messageTime.toLocalDateTime(),
                created == null ? null : created.toLocalDateTime(),
                updated == null ? null : updated.toLocalDateTime()
        );
    };

    private final JdbcTemplate jdbc;

    public WeComArchiveFileRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 幂等插入：同一个 msg_id 只建一个任务。 */
    public int insert(String msgId, String roomId, String groupName, String senderId, String senderName,
                      String fileName, String fileExt, long fileSize, String md5, String sdkFileId,
                      String parseStatus, String notifyStatus, String parseError, LocalDateTime messageTime,
                      LocalDateTime now) {
        Timestamp ts = Timestamp.valueOf(now);
        Timestamp msgTs = messageTime == null ? null : Timestamp.valueOf(messageTime);
        return jdbc.update("INSERT IGNORE INTO wecom_archive_file_task "
                        + "(msg_id, room_id, group_name, sender_id, sender_name, file_name, file_ext, file_size, md5, "
                        + "sdk_file_id, parse_status, notify_status, parse_error, message_time, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                msgId, roomId, groupName, senderId, senderName, fileName, fileExt, fileSize, md5,
                sdkFileId == null ? "" : sdkFileId, parseStatus, notifyStatus,
                parseError == null ? "" : truncate(parseError, 900), msgTs, ts, ts);
    }

    public ArchiveFileTask findById(long id) {
        List<ArchiveFileTask> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM wecom_archive_file_task WHERE id = ?", ROW, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public ArchiveFileTask findByFormTaskId(String formTaskId) {
        if (formTaskId == null || formTaskId.isBlank()) return null;
        List<ArchiveFileTask> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM wecom_archive_file_task WHERE form_task_id = ? "
                        + "ORDER BY id DESC LIMIT 1", ROW, formTaskId.trim());
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<ArchiveFileTask> recent(int limit) {
        int safe = Math.max(1, Math.min(200, limit));
        return jdbc.query("SELECT " + COLUMNS + " FROM wecom_archive_file_task "
                + "WHERE parse_status NOT IN ('ignored', 'held') ORDER BY id DESC LIMIT ?", ROW, safe);
    }

    public List<ArchiveFileTask> findHeld(int limit) {
        int safe = Math.max(1, Math.min(200, limit));
        return jdbc.query("SELECT " + COLUMNS + " FROM wecom_archive_file_task "
                + "WHERE parse_status IN ('held', 'out_of_scope') "
                + "ORDER BY COALESCE(message_time, created_at) DESC, id DESC LIMIT ?",
                ROW, safe);
    }

    public int countHeld() {
        return (int) count("SELECT COUNT(*) FROM wecom_archive_file_task "
                + "WHERE parse_status IN ('held', 'out_of_scope')");
    }

    /** 非入固文件：不下载、不解析、不回群，只在「文件未处理」里列出。 */
    public int markOutOfScope(long id, String reason, LocalDateTime now) {
        return jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'out_of_scope', parse_error = ?, "
                        + "notify_status = 'skipped', notify_error = '', notify_force = 0, updated_at = ? "
                        + "WHERE id = ? AND parse_status = 'pending'",
                truncate(reason, 900), Timestamp.valueOf(now), id);
    }

    /** 人工确认处理停机期间的文件：转入自动下载解析，并允许回群。 */
    public int releaseHeld(long id, LocalDateTime now) {
        return jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'pending', parse_error = '', "
                        + "parse_percent = 0, parse_stage = '', notify_status = 'pending', notify_error = '', "
                        + "notify_force = 1, updated_at = ? WHERE id = ? AND parse_status = 'held'",
                Timestamp.valueOf(now), id);
    }

    /** 从「文件未处理」列表去掉这条提示，不再下载解析，也不回群。 */
    public int ignoreHeld(long id, LocalDateTime now) {
        return jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'ignored', "
                        + "parse_error = '人工删除未处理提示', notify_status = 'skipped', notify_error = '', "
                        + "updated_at = ? WHERE id = ? AND parse_status IN ('held', 'out_of_scope')",
                Timestamp.valueOf(now), id);
    }

    /** 进程中断时卡在下载/上传中的任务重新排队。 */
    public int recoverInterrupted(LocalDateTime now) {
        return jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'pending', parse_error = '', "
                        + "updated_at = ? WHERE parse_status IN ('downloading', 'uploading')",
                Timestamp.valueOf(now));
    }

    public List<ArchiveFileTask> findByStatus(String status, int limit) {
        int safe = Math.max(1, Math.min(50, limit));
        return jdbc.query("SELECT " + COLUMNS + " FROM wecom_archive_file_task "
                + "WHERE parse_status = ? ORDER BY id ASC LIMIT ?", ROW, status, safe);
    }

    /** 某个群内某个发送人的已解析任务（最新在前），用于匹配“补充：…”回复。 */
    public List<ArchiveFileTask> findPendingBySender(String roomId, String senderId, int limit) {
        int safe = Math.max(1, Math.min(50, limit));
        return jdbc.query("SELECT " + COLUMNS + " FROM wecom_archive_file_task "
                        + "WHERE room_id = ? AND sender_id = ? AND parse_status = 'parsed' "
                        + "AND form_task_id <> '' ORDER BY id DESC LIMIT ?",
                ROW, roomId == null ? "" : roomId, senderId == null ? "" : senderId, safe);
    }

    public List<ArchiveFileTask> findNotifyReady(int limit) {
        int safe = Math.max(1, Math.min(50, limit));
        return jdbc.query("SELECT " + COLUMNS + " FROM wecom_archive_file_task "
                + "WHERE parse_status = 'parsed' AND notify_status = 'pending' "
                + "AND item_count > 0 AND missing_text IS NOT NULL AND missing_text <> '' "
                + "ORDER BY id ASC LIMIT ?", ROW, safe);
    }

    /**
     * 同群、同 MD5 的已成功提醒任务（用于“相同文件不重复群提醒”）。
     * 只看真正发送成功的记录，发送失败不会挡住后续上传的提示。
     */
    public Long findRecentSentDuplicate(long selfId, String roomId, String md5, LocalDateTime since) {
        if (roomId == null || roomId.isBlank() || md5 == null || md5.isBlank() || since == null) return null;
        List<Long> ids = jdbc.query("SELECT id FROM wecom_archive_file_task "
                        + "WHERE id <> ? AND room_id = ? AND md5 = ? AND parse_status = 'parsed' "
                        + "AND notify_status = 'sent' AND COALESCE(message_time, created_at) >= ? "
                        + "ORDER BY COALESCE(message_time, created_at) DESC, id DESC LIMIT 1",
                (rs, rowNum) -> rs.getLong("id"), selfId, roomId, md5, Timestamp.valueOf(since));
        return ids.isEmpty() ? null : ids.get(0);
    }

    /** 解析完成但未识别到物品的任务：需要在群里回复解析失败提示。 */
    public List<ArchiveFileTask> findParseErrorNotifyReady(int limit) {
        int safe = Math.max(1, Math.min(50, limit));
        return jdbc.query("SELECT " + COLUMNS + " FROM wecom_archive_file_task "
                + "WHERE notify_status = 'pending' AND ("
                + "(parse_status = 'parsed' AND item_count <= 0) "
                + "OR (parse_status = 'error' AND parse_error LIKE '%其他压缩包%')"
                + ") ORDER BY id ASC LIMIT ?", ROW, safe);
    }

    /** 只有仍处于 pending 的任务才会被领走，避免并发重复处理。 */
    public boolean claimPending(long id, LocalDateTime now) {
        return jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'downloading', updated_at = ? "
                + "WHERE id = ? AND parse_status = 'pending'", Timestamp.valueOf(now), id) > 0;
    }

    public void markUploading(long id, String localPath, LocalDateTime now) {
        jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'uploading', local_path = ?, updated_at = ? "
                + "WHERE id = ?", localPath, Timestamp.valueOf(now), id);
    }

    public void markParsing(long id, String formTaskId, String jobId, String localPath, LocalDateTime now) {
        jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'parsing', parse_percent = 0, "
                        + "parse_stage = '已提交解析', form_task_id = ?, parse_job_id = ?, local_path = ?, "
                        + "parse_error = '', updated_at = ? WHERE id = ?",
                formTaskId == null ? "" : formTaskId, jobId == null ? "" : jobId, localPath == null ? "" : localPath,
                Timestamp.valueOf(now), id);
    }

    public void updateProgress(long id, int percent, String stage, LocalDateTime now) {
        jdbc.update("UPDATE wecom_archive_file_task SET parse_percent = ?, parse_stage = ?, updated_at = ? "
                        + "WHERE id = ? AND parse_status = 'parsing'",
                Math.max(0, Math.min(100, percent)), stage == null ? "" : truncate(stage, 120),
                Timestamp.valueOf(now), id);
    }

    public void markParsed(long id, String formTaskId, int itemCount, String missingJson, String missingText,
                           String resultJson, String notifyStatus, LocalDateTime now) {
        jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'parsed', parse_percent = 100, "
                        + "parse_stage = '解析完成', form_task_id = ?, item_count = ?, missing_json = ?, "
                        + "missing_text = ?, result_json = ?, parse_error = '', notify_status = ?, "
                        + "notify_error = '', notify_force = 0, updated_at = ? WHERE id = ?",
                formTaskId == null ? "" : formTaskId, itemCount, missingJson, missingText, resultJson,
                notifyStatus, Timestamp.valueOf(now), id);
    }

    /** 补充信息后更新剩余缺项和解析结果（生成结果也保存在 result_json 中）。 */
    public void updateAfterSupplement(long id, String missingJson, String resultJson, LocalDateTime now) {
        jdbc.update("UPDATE wecom_archive_file_task SET missing_json = ?, result_json = ?, updated_at = ? "
                + "WHERE id = ?", missingJson, resultJson, Timestamp.valueOf(now), id);
    }

    public void markParseError(long id, String error, LocalDateTime now) {
        jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'error', parse_error = ?, updated_at = ? "
                + "WHERE id = ?", truncate(error, 900), Timestamp.valueOf(now), id);
    }

    public void markNotify(long id, String status, String error, String text, LocalDateTime now) {
        jdbc.update("UPDATE wecom_archive_file_task SET notify_status = ?, notify_error = ?, notify_text = ?, "
                        + "notify_force = 0, "
                        + "updated_at = ? WHERE id = ?",
                status, truncate(error, 900), text, Timestamp.valueOf(now), id);
    }

    public int resetRetry(long id, LocalDateTime now) {
        return jdbc.update("UPDATE wecom_archive_file_task SET parse_status = 'pending', parse_error = '', "
                        + "parse_percent = 0, parse_stage = '', notify_status = 'pending', notify_error = '', "
                        + "notify_force = 0, "
                        + "updated_at = ? WHERE id = ? AND (parse_status IN ('error', 'ignored') "
                        + "OR (parse_status = 'parsed' AND item_count <= 0))",
                Timestamp.valueOf(now), id);
    }

    /** 运营手动重发提示：置 notify_force=1 绕过历史/重复保护，仅自动流程受限。 */
    public int resetNotify(long id, LocalDateTime now) {
        return jdbc.update("UPDATE wecom_archive_file_task SET notify_status = 'pending', notify_error = '', "
                        + "notify_force = 1, "
                        + "updated_at = ? WHERE id = ? AND parse_status = 'parsed'",
                Timestamp.valueOf(now), id);
    }

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE parse_status NOT IN ('ignored', 'held')"));
        out.put("held", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE parse_status = 'held'"));
        out.put("pending", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE parse_status = 'pending'"));
        out.put("downloading", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE parse_status IN ('downloading','uploading')"));
        out.put("parsing", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE parse_status = 'parsing'"));
        out.put("parsed", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE parse_status = 'parsed'"));
        out.put("error", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE parse_status = 'error'"));
        out.put("notified", count("SELECT COUNT(*) FROM wecom_archive_file_task WHERE notify_status = 'sent'"));
        return out;
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0L : n;
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
