package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.config.WeComArchiveSettings;
import com.ragmonitor.wecom.WeComChatDirectory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 群名、发送人姓名的解析与缓存。
 *
 * <p>群名走 {@code msgaudit/groupchat/get}；内部 userid 的姓名走 {@code user/get}；
 * 智能机器人回调里的 open_userid 先走 {@code batch/openuserid_to_userid} 转成明文 userid。
 * 前端只需要调用 display* 方法，拿到的直接是可展示的群名/姓名。</p>
 */
@Slf4j
@Service
public class WeComArchiveDirectory {
    private static final int ERR_ONLY_INNER_ROOM = 301059;
    private static final int ERR_INVALID_ROOM_PARAM = 301039;
    private static final int ERR_NO_CONTACT_PRIVILEGE = 60011;
    private static final int ERR_INVALID_USERID = 60111;

    private final WeComArchiveSettings settings;
    private final WeComArchiveOpenApi api;
    private final WeComDirectoryRepository repository;
    private final WeComChatDirectory manualDirectory;
    private final ObjectMapper json;

    public WeComArchiveDirectory(WeComArchiveSettings settings, WeComArchiveOpenApi api,
                                 WeComDirectoryRepository repository, WeComChatDirectory manualDirectory,
                                 ObjectMapper json) {
        this.settings = settings;
        this.api = api;
        this.repository = repository;
        this.manualDirectory = manualDirectory;
        this.json = json;
    }

    /** 查询官方群名；外部群或查询失败时返回空字符串。 */
    public synchronized String groupName(String roomId) {
        if (roomId == null || roomId.isBlank() || settings.corpId().isBlank() || settings.secret().isBlank()) {
            return "";
        }
        WeComDirectoryRepository.GroupCache cached = repository.findGroup(roomId);
        if (cached != null) {
            if ("api".equals(cached.nameSource()) && !cached.roomName().isBlank()) return cached.roomName();
            if ("unsupported".equals(cached.nameSource())) return "";
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            JsonNode root = api.groupChat(roomId);
            int errcode = root.path("errcode").asInt(-1);
            if (errcode == 0) {
                String name = root.path("roomname").asText("");
                String creator = root.path("creator").asText("");
                String notice = root.path("notice").asText("");
                JsonNode members = root.path("members");
                int memberCount = members.isArray() ? members.size() : 0;
                String membersJson = members.isArray() ? members.toString() : "[]";
                repository.saveGroup(roomId, name, creator, notice, memberCount, membersJson, "api", now);
                return name;
            }
            if (errcode == ERR_ONLY_INNER_ROOM || errcode == ERR_INVALID_ROOM_PARAM) {
                repository.saveGroup(roomId, "", "", "", 0, "[]", "unsupported", now);
                log.debug("[wecom-archive] 群名不可解析（非内部群/无效 roomid）roomid={}", mask(roomId));
                return "";
            }
            log.warn("[wecom-archive] 获取群名失败 roomid={} errcode={} errmsg={}",
                    mask(roomId), errcode, root.path("errmsg").asText(""));
            return "";
        } catch (Exception e) {
            log.warn("[wecom-archive] 获取群名异常 roomid={}：{}", mask(roomId), e.getMessage());
            return "";
        }
    }

    public boolean isUnsupportedGroup(String roomId) {
        if (roomId == null || roomId.isBlank()) return false;
        WeComDirectoryRepository.GroupCache cached = repository.findGroup(roomId);
        return cached != null && "unsupported".equals(cached.nameSource());
    }

    /** 前端展示用群名：优先官方群名，其次手工映射，最后显示“未知群聊”（绝不返回 roomid）。 */
    public synchronized String displayGroupName(String roomId) {
        if (roomId == null || roomId.isBlank()) return "";
        if (roomId.startsWith("single:")) return "单聊";
        String name = groupName(roomId);
        if (!name.isBlank()) return name;
        String manual = manualDirectory.nameOf(roomId);
        if (!manual.isBlank()) return manual;
        return "未知群聊";
    }

    /** 查询内部 userid 的姓名；无权限/查不到时返回空字符串。 */
    public synchronized String userName(String userId) {
        if (userId == null || userId.isBlank() || settings.corpId().isBlank() || settings.secret().isBlank()) {
            return "";
        }
        WeComDirectoryRepository.UserCache cached = repository.findUser(userId);
        if (cached != null) {
            if (!cached.name().isBlank()) return cached.name();
            if (cached.fetchedAt().isAfter(LocalDateTime.now().minusMinutes(10))) return "";
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            JsonNode root = api.getUser(userId);
            int errcode = root.path("errcode").asInt(-1);
            if (errcode == 0) {
                String name = root.path("name").asText("");
                repository.saveUser(userId, name, now);
                return name;
            }
            if (errcode == ERR_NO_CONTACT_PRIVILEGE || errcode == ERR_INVALID_USERID) {
                repository.saveUser(userId, "", now);
                log.debug("[wecom-archive] 无权限或不存在 userid={} errcode={}", mask(userId), errcode);
                return "";
            }
            log.debug("[wecom-archive] 查询姓名失败 userid={} errcode={} errmsg={}",
                    mask(userId), errcode, root.path("errmsg").asText(""));
            return "";
        } catch (Exception e) {
            log.debug("[wecom-archive] 查询姓名异常 userid={}：{}", mask(userId), e.getMessage());
            return "";
        }
    }

    /** 智能机器人回调里的 open_userid（wo...）-> 明文 userid -> 姓名。 */
    public synchronized String userNameByOpenId(String openUserId) {
        if (openUserId == null || openUserId.isBlank()) return "";
        WeComDirectoryRepository.OpenUserCache link = repository.findOpenUser(openUserId);
        if (link != null && !link.userId().isBlank()) {
            String name = userName(link.userId());
            if (!name.isBlank()) return name;
        }
        try {
            JsonNode root = api.convertOpenUserIds(List.of(openUserId));
            int errcode = root.path("errcode").asInt(-1);
            if (errcode == 0) {
                JsonNode list = root.path("userid_list");
                if (list.isArray()) {
                    for (JsonNode item : list) {
                        if (openUserId.equals(item.path("open_userid").asText(""))) {
                            String userId = item.path("userid").asText("");
                            if (!userId.isBlank()) {
                                repository.saveOpenUser(openUserId, userId, LocalDateTime.now());
                                return userName(userId);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.debug("[wecom-archive] open_userid 转换异常 openId={}：{}", mask(openUserId), e.getMessage());
        }
        // 如果机器人创建者是超级管理员，回调里可能直接就是明文 userid，直接尝试一次。
        return userName(openUserId);
    }

    /** 存档消息的 from（内部为明文 userid）-> 展示姓名。 */
    public synchronized String displayUserName(String userId) {
        if (userId == null || userId.isBlank()) return "未知成员";
        String name = userName(userId);
        if (name.isBlank() && (userId.startsWith("wo") || userId.startsWith("wm"))) {
            name = userNameByOpenId(userId);
        }
        return name.isBlank() ? "未知成员" : name;
    }

    /** 现有智能机器人回调的 from.userid（open_userid）-> 展示姓名。 */
    public synchronized String displayUserNameForWeComAsker(String asker) {
        if (asker == null || asker.isBlank()) return "未知成员";
        String name = userNameByOpenId(asker);
        if (name.isBlank()) name = userName(asker);
        return name.isBlank() ? "未知成员" : name;
    }

    private static String mask(String value) {
        if (value == null || value.isBlank()) return "";
        return value.length() <= 6 ? "***" : value.substring(0, 3) + "…" + value.substring(value.length() - 2);
    }
}
