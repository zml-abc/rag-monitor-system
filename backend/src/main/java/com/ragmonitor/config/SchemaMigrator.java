package com.ragmonitor.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 轻量、幂等的表结构迁移。
 *
 * <p>{@code schema.sql} 用的是 {@code CREATE TABLE IF NOT EXISTS}，已存在的表不会自动补列，
 * 因此这里按 information_schema 判断后再 ALTER，避免每次启动重复执行报错。</p>
 */
@Slf4j
@Component
public class SchemaMigrator {
    private final JdbcTemplate jdbc;

    public SchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void migrate() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS app_session ("
                + "token_hash CHAR(64) PRIMARY KEY,"
                + "user_id BIGINT NULL,"
                + "username VARCHAR(64) NOT NULL DEFAULT '',"
                + "email VARCHAR(128) NOT NULL DEFAULT '',"
                + "role VARCHAR(16) NOT NULL DEFAULT 'user',"
                + "created_at DATETIME NOT NULL,"
                + "expires_at DATETIME NOT NULL,"
                + "KEY idx_session_user (user_id),"
                + "KEY idx_session_expires (expires_at)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
        ensureColumn("app_user", "role", "VARCHAR(16) NOT NULL DEFAULT 'user'");
        ensureColumn("app_user", "status", "VARCHAR(16) NOT NULL DEFAULT 'active'");
        ensureColumn("app_user", "last_login_at", "DATETIME NULL");
        ensureColumn("ask_log", "reply", "TEXT NULL");
        ensureColumn("ask_log", "reply_mode", "VARCHAR(32) NOT NULL DEFAULT ''");
        ensureColumn("ask_log", "asker", "VARCHAR(128) NOT NULL DEFAULT ''");
        ensureColumn("ask_log", "conversation", "VARCHAR(255) NOT NULL DEFAULT ''");
        backfillAskLogContacts();
        // 群文件提示保护：记录企微消息原始时间，并保留运营人员“手动发送群提示”的覆盖能力。
        ensureColumn("wecom_archive_file_task", "message_time", "DATETIME(3) NULL");
        ensureColumn("wecom_archive_file_task", "notify_force", "TINYINT NOT NULL DEFAULT 0");
        ensureColumn("wecom_archive_cursor", "last_alive_at", "DATETIME(3) NULL");
        ensureColumn("wecom_archive_cursor", "started_at", "DATETIME(3) NULL");
        backfillArchiveMessageTime();
    }

    /**
     * 兼容上线前的已回答记录：ask_log 当时还没有保存发送人和会话。
     * 用 wecom_message 中同一提问、时间最接近的一条补齐；只补空字段，可重复执行。
     */
    private void backfillAskLogContacts() {
        Integer messages = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_name = 'wecom_message'",
                Integer.class);
        if (messages == null || messages == 0) return;
        try {
            int updated = jdbc.update("UPDATE ask_log a SET "
                    + "a.asker = CASE WHEN a.asker = '' THEN COALESCE((SELECT m.user_id FROM wecom_message m "
                    + "WHERE m.content = a.question AND m.created_at BETWEEN DATE_SUB(a.created_at, INTERVAL 600 SECOND) "
                    + "AND DATE_ADD(a.created_at, INTERVAL 10 SECOND) "
                    + "ORDER BY ABS(TIMESTAMPDIFF(SECOND, m.created_at, a.created_at)) ASC LIMIT 1), '') ELSE a.asker END, "
                    + "a.conversation = CASE WHEN a.conversation = '' THEN COALESCE((SELECT m.chat_id FROM wecom_message m "
                    + "WHERE m.content = a.question AND m.created_at BETWEEN DATE_SUB(a.created_at, INTERVAL 600 SECOND) "
                    + "AND DATE_ADD(a.created_at, INTERVAL 10 SECOND) "
                    + "ORDER BY ABS(TIMESTAMPDIFF(SECOND, m.created_at, a.created_at)) ASC LIMIT 1), '') ELSE a.conversation END "
                    + "WHERE a.client = 'aibot' AND (a.asker = '' OR a.conversation = '')");
            if (updated > 0) log.info("[schema] backfilled ask_log asker/conversation rows={}", updated);
        } catch (Exception e) {
            log.warn("[schema] backfill ask_log asker/conversation failed: {}", e.getMessage());
        }
    }

    private void ensureColumn(String table, String column, String definition) {
        Integer tables = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_name = ?",
                Integer.class, table);
        // 表还没建出来时交给 schema.sql（其中已包含新列），这里直接跳过，避免启动顺序问题。
        if (tables == null || tables == 0) return;
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                Integer.class, table, column);
        if (existing != null && existing > 0) return;
        jdbc.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + definition);
        log.info("[schema] added column {}.{}", table, column);
    }

    /** 老的群文件任务没有 message_time：先从会话存档取原始 msg_time，取不到再用任务创建时间兜底。 */
    private void backfillArchiveMessageTime() {
        try {
            jdbc.update("UPDATE wecom_archive_file_task t JOIN wecom_archive_message m ON m.msg_id = t.msg_id "
                    + "SET t.message_time = m.msg_time WHERE t.message_time IS NULL AND m.msg_time IS NOT NULL");
            jdbc.update("UPDATE wecom_archive_file_task SET message_time = created_at WHERE message_time IS NULL");
        } catch (Exception e) {
            log.warn("[schema] backfill wecom_archive_file_task.message_time failed: {}", e.getMessage());
        }
    }
}
