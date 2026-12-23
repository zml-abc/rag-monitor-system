package com.ragmonitor.wecom.archive;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/** 群名、群成员和联系人姓名的本地缓存。 */
@Repository
public class WeComDirectoryRepository {
    public record GroupCache(String roomId, String roomName, String creator, String notice,
                             int memberCount, String membersJson, String nameSource, LocalDateTime fetchedAt) {
    }

    public record UserCache(String userId, String name, LocalDateTime fetchedAt) {
    }

    public record OpenUserCache(String openUserId, String userId, LocalDateTime fetchedAt) {
    }

    private static final RowMapper<GroupCache> GROUP_ROW = (rs, rowNum) -> new GroupCache(
            rs.getString("room_id"),
            rs.getString("room_name"),
            rs.getString("creator"),
            rs.getString("notice"),
            rs.getInt("member_count"),
            rs.getString("members_json"),
            rs.getString("name_source"),
            rs.getTimestamp("fetched_at").toLocalDateTime()
    );
    private static final RowMapper<UserCache> USER_ROW = (rs, rowNum) -> new UserCache(
            rs.getString("user_id"), rs.getString("name"),
            rs.getTimestamp("fetched_at").toLocalDateTime()
    );
    private static final RowMapper<OpenUserCache> OPEN_ROW = (rs, rowNum) -> new OpenUserCache(
            rs.getString("open_user_id"), rs.getString("user_id"),
            rs.getTimestamp("fetched_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbc;

    public WeComDirectoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public GroupCache findGroup(String roomId) {
        List<GroupCache> rows = jdbc.query(
                "SELECT room_id, room_name, creator, notice, member_count, members_json, name_source, fetched_at "
                        + "FROM wecom_archive_group WHERE room_id = ?", GROUP_ROW, roomId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void saveGroup(String roomId, String roomName, String creator, String notice,
                          int memberCount, String membersJson, String source, LocalDateTime fetchedAt) {
        Timestamp ts = Timestamp.valueOf(fetchedAt);
        jdbc.update("INSERT IGNORE INTO wecom_archive_group "
                        + "(room_id, room_name, creator, notice, member_count, members_json, name_source, fetched_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                roomId, roomName, creator, notice, memberCount, membersJson, source, ts);
        jdbc.update("UPDATE wecom_archive_group SET room_name = ?, creator = ?, notice = ?, member_count = ?, "
                        + "members_json = ?, name_source = ?, fetched_at = ? WHERE room_id = ?",
                roomName, creator, notice, memberCount, membersJson, source, ts, roomId);
    }

    public UserCache findUser(String userId) {
        List<UserCache> rows = jdbc.query(
                "SELECT user_id, name, fetched_at FROM wecom_archive_user WHERE user_id = ?", USER_ROW, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void saveUser(String userId, String name, LocalDateTime fetchedAt) {
        Timestamp ts = Timestamp.valueOf(fetchedAt);
        jdbc.update("INSERT IGNORE INTO wecom_archive_user (user_id, name, fetched_at) VALUES (?, ?, ?)",
                userId, name, ts);
        jdbc.update("UPDATE wecom_archive_user SET name = ?, fetched_at = ? WHERE user_id = ?",
                name, ts, userId);
    }

    public OpenUserCache findOpenUser(String openUserId) {
        List<OpenUserCache> rows = jdbc.query(
                "SELECT open_user_id, user_id, fetched_at FROM wecom_archive_open_user WHERE open_user_id = ?",
                OPEN_ROW, openUserId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void saveOpenUser(String openUserId, String userId, LocalDateTime fetchedAt) {
        Timestamp ts = Timestamp.valueOf(fetchedAt);
        jdbc.update("INSERT IGNORE INTO wecom_archive_open_user (open_user_id, user_id, fetched_at) VALUES (?, ?, ?)",
                openUserId, userId, ts);
        jdbc.update("UPDATE wecom_archive_open_user SET user_id = ?, fetched_at = ? WHERE open_user_id = ?",
                userId, ts, openUserId);
    }

}
