package com.ragmonitor.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ragmonitor.mapper.AppSessionMapper;
import com.ragmonitor.mapper.AppSettingMapper;
import com.ragmonitor.mapper.AppUserMapper;
import com.ragmonitor.model.AppSession;
import com.ragmonitor.model.AppSetting;
import com.ragmonitor.model.AppUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工作台登录、账号注册、密码重置与会话管理。
 *
 * <p>账号密码使用 PBKDF2 哈希；旧的单管理员密码继续保留：
 * 账号 {@code admin}（或账号留空）仍然使用 {@code app.admin-password} /
 * {@code app_setting.admin.password_hash} 登录。</p>
 *
 * <p>会话写入 {@code app_session} 表，只保存 token 的 SHA-256。这样后端重启后
 * 已登录用户不会被强制退出；改密、重置、禁用或删除账号会立即删除对应会话。</p>
 */
@Service
public class AuthService {
    private static final String PASSWORD_SETTING_KEY = "admin.password_hash";
    private static final int RESET_MINUTES = 10;
    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppSettingMapper settings;
    private final AppUserMapper users;
    private final AppSessionMapper sessions;
    private final String configuredPassword;
    private final boolean allowRegister;
    private final int sessionHours;
    private final boolean resetCodeInResponse;

    private final Map<String, ResetCode> resetCodes = new ConcurrentHashMap<>();
    private final Map<String, AttemptWindow> resetRequests = new ConcurrentHashMap<>();

    private volatile String passwordHash;
    private volatile boolean loaded;

    public AuthService(AppSettingMapper settings,
                       AppUserMapper users,
                       AppSessionMapper sessions,
                       @Value("${app.admin-password:}") String configuredPassword,
                       @Value("${app.auth.allow-register:true}") boolean allowRegister,
                       @Value("${app.auth.session-hours:12}") int sessionHours,
                       @Value("${app.auth.reset-code-in-response:false}") boolean resetCodeInResponse) {
        this.settings = settings;
        this.users = users;
        this.sessions = sessions;
        this.configuredPassword = configuredPassword == null ? "" : configuredPassword;
        this.allowRegister = allowRegister;
        this.sessionHours = sessionHours > 0 ? sessionHours : 12;
        this.resetCodeInResponse = resetCodeInResponse;
    }

    /**
     * 账号登录。账号可以是用户名或邮箱；账号 {@code admin} / 留空时使用管理员密码。
     * 返回 null 表示账号或密码不正确（不区分账号不存在与密码错误，避免枚举）。
     */
    public AuthResult login(String account, String password) {
        String accountValue = clean(account);
        if (accountValue.isEmpty() || isAdminAccount(accountValue)) {
            if (!verify(password)) return null;
            return issueAdminSession();
        }
        AppUser user = findUser(accountValue);
        if (user == null || !isActive(user)) return null;
        if (!PasswordHasher.matches(password == null ? "" : password, user.getPasswordHash())) return null;

        LocalDateTime now = LocalDateTime.now();
        user.setLastLoginAt(now);
        user.setUpdatedAt(now);
        users.updateById(user);
        return issueUserSession(user);
    }

    /** 兼容旧调用：只传密码时按管理员登录。 */
    public String login(String password) {
        AuthResult result = login("admin", password);
        return result == null ? null : result.token();
    }

    /** 注册并自动登录。 */
    public AuthResult register(String username, String email, String password) {
        if (!allowRegister) throw new IllegalArgumentException("管理员未开放注册");
        String name = clean(username);
        String mail = clean(email).toLowerCase(Locale.ROOT);
        String raw = password == null ? "" : password;

        if (!name.matches("^[\\p{L}\\p{N}_.-]{2,32}$")) {
            throw new IllegalArgumentException("用户名需 2-32 个字符，只能包含字母、数字、下划线、点或短横线");
        }
        if (isAdminAccount(name)) throw new IllegalArgumentException("该用户名不可用");
        if (!mail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new IllegalArgumentException("请输入有效的邮箱");
        }
        if (raw.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("密码至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        if (users.selectCount(new LambdaQueryWrapper<AppUser>().eq(AppUser::getUsername, name)) > 0) {
            throw new IllegalArgumentException("用户名已存在");
        }
        if (users.selectCount(new LambdaQueryWrapper<AppUser>().eq(AppUser::getEmail, mail)) > 0) {
            throw new IllegalArgumentException("该邮箱已注册");
        }

        LocalDateTime now = LocalDateTime.now();
        AppUser row = new AppUser();
        row.setUsername(name);
        row.setEmail(mail);
        row.setPasswordHash(PasswordHasher.hash(raw));
        row.setRole("user");
        row.setStatus("active");
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        users.insert(row);
        return issueUserSession(row);
    }

    /**
     * 生成密码重置码。本地部署未配置邮件服务，调用方会把重置码直接返回给页面，
     * 页面上会明确提示“本地部署，重置码仅本次有效”。
     */
    public ResetRequest requestReset(String email) {
        String mail = clean(email).toLowerCase(Locale.ROOT);
        if (mail.isEmpty()) throw new IllegalArgumentException("请输入邮箱");
        if (findUserByEmail(mail) == null) throw new IllegalArgumentException("该邮箱尚未注册");
        if (!allowResetRequest(mail)) {
            throw new IllegalArgumentException("重置请求过于频繁，请 10 分钟后再试");
        }
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        resetCodes.put(mail, new ResetCode(code, Instant.now().plus(RESET_MINUTES, ChronoUnit.MINUTES)));
        if (resetCodeInResponse) {
            return new ResetRequest(code, code, "本地部署未配置邮件服务，本次重置码已直接返回，10 分钟内有效。");
        }
        return new ResetRequest(code, "", "重置码已生成。当前未配置邮件服务，请联系管理员重置密码。");
    }

    /** 用重置码修改账号密码，并让该账号所有旧会话失效。 */
    public void resetPassword(String email, String code, String password) {
        String mail = clean(email).toLowerCase(Locale.ROOT);
        String raw = password == null ? "" : password;
        if (mail.isEmpty()) throw new IllegalArgumentException("请输入邮箱");
        if (raw.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("新密码至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        ResetCode entry = resetCodes.get(mail);
        if (entry == null) throw new IllegalArgumentException("请先获取重置码");
        if (entry.expiresAt.isBefore(Instant.now())) {
            resetCodes.remove(mail);
            throw new IllegalArgumentException("重置码已过期，请重新获取");
        }
        if (!entry.code.equals(clean(code))) {
            int attempts = entry.attempts.incrementAndGet();
            if (attempts >= 5) {
                resetCodes.remove(mail);
                throw new IllegalArgumentException("重置码错误次数过多，请重新获取");
            }
            throw new IllegalArgumentException("重置码不正确");
        }
        AppUser user = findUserByEmail(mail);
        if (user == null) throw new IllegalArgumentException("该邮箱尚未注册");
        user.setPasswordHash(PasswordHasher.hash(raw));
        user.setUpdatedAt(LocalDateTime.now());
        users.updateById(user);
        deleteSessionsForUser(user.getId());
        resetCodes.remove(mail);
    }

    /** 校验 token 并返回会话；过期会话会顺手删除。 */
    public AppSession session(String token) {
        if (token == null || token.isBlank()) return null;
        String hash = hashToken(token);
        AppSession session = sessions.selectById(hash);
        if (session == null) return null;
        if (session.getExpiresAt() == null || !session.getExpiresAt().isAfter(LocalDateTime.now())) {
            sessions.deleteById(hash);
            return null;
        }
        return session;
    }

    public boolean valid(String token) {
        return session(token) != null;
    }

    public void logout(String token) {
        if (token == null || token.isBlank()) return;
        sessions.deleteById(hashToken(token));
    }

    public String tokenFrom(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) return header.substring(7).trim();
        return request.getHeader("X-Admin-Token");
    }

    public boolean isDefaultPassword() {
        ensureLoaded();
        return passwordHash.isBlank() && (configuredPassword == null || configuredPassword.isBlank());
    }

    /** 修改管理员密码；其他管理员会话立即失效（保留当前会话可选）。 */
    public void changePassword(String password) {
        changePassword(password, null);
    }

    public void changePassword(String password, String keepToken) {
        if (password == null || password.trim().length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("密码至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        ensureLoaded();
        String hash = PasswordHasher.hash(password);
        upsertSetting(PASSWORD_SETTING_KEY, hash);
        this.passwordHash = hash;
        deleteAdminSessions(keepToken == null ? null : hashToken(keepToken));
    }

    /**
     * 登录用户自助修改密码。成功后会签发新 token，调用方应使用新 token 覆盖本地登录态。
     */
    public AuthResult changeOwnPassword(AppSession session, String oldPassword, String newPassword) {
        if (session == null) throw new IllegalArgumentException("未登录");
        if (newPassword == null || newPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("新密码至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        if (session.getUserId() == null) {
            if (!verify(oldPassword)) throw new IllegalArgumentException("原密码不正确");
            changePassword(newPassword);
            return issueAdminSession();
        }

        AppUser user = users.selectById(session.getUserId());
        if (user == null) {
            logoutByHash(session.getTokenHash());
            throw new IllegalArgumentException("账号不存在");
        }
        if (!PasswordHasher.matches(oldPassword == null ? "" : oldPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("原密码不正确");
        }
        user.setPasswordHash(PasswordHasher.hash(newPassword));
        user.setUpdatedAt(LocalDateTime.now());
        users.updateById(user);
        deleteSessionsForUser(user.getId());
        return issueUserSession(user);
    }

    /* ---------- 用户管理（管理员接口使用） ---------- */

    public List<AppUser> listUsers() {
        return users.selectList(new LambdaQueryWrapper<AppUser>().orderByAsc(AppUser::getId));
    }

    public AppUser requireUser(Long id) {
        AppUser user = id == null ? null : users.selectById(id);
        if (user == null) throw new IllegalArgumentException("用户不存在");
        return user;
    }

    public void updateRole(Long id, String role) {
        String next = clean(role).toLowerCase(Locale.ROOT);
        if (!"admin".equals(next) && !"user".equals(next)) {
            throw new IllegalArgumentException("角色只能是 admin 或 user");
        }
        AppUser user = requireUser(id);
        user.setRole(next);
        user.setUpdatedAt(LocalDateTime.now());
        users.updateById(user);
        // 角色变了，旧会话里的角色不再可信，强制重新登录。
        deleteSessionsForUser(id);
    }

    public void updateStatus(Long id, String status) {
        String next = clean(status).toLowerCase(Locale.ROOT);
        if (!"active".equals(next) && !"disabled".equals(next)) {
            throw new IllegalArgumentException("状态只能是 active 或 disabled");
        }
        AppUser user = requireUser(id);
        user.setStatus(next);
        user.setUpdatedAt(LocalDateTime.now());
        users.updateById(user);
        if ("disabled".equals(next)) deleteSessionsForUser(id);
    }

    public void adminResetPassword(Long id, String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("新密码至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        AppUser user = requireUser(id);
        user.setPasswordHash(PasswordHasher.hash(password));
        user.setUpdatedAt(LocalDateTime.now());
        users.updateById(user);
        deleteSessionsForUser(id);
    }

    public void deleteUser(Long id) {
        AppUser user = requireUser(id);
        deleteSessionsForUser(user.getId());
        users.deleteById(user.getId());
    }

    public static String roleOf(AppUser user) {
        if (user == null || user.getRole() == null || user.getRole().isBlank()) return "user";
        return "admin".equalsIgnoreCase(user.getRole()) ? "admin" : "user";
    }

    public static boolean isActive(AppUser user) {
        if (user == null) return false;
        String status = user.getStatus();
        return status == null || status.isBlank() || "active".equalsIgnoreCase(status);
    }

    /* ---------- 内部 ---------- */

    private AuthResult issueAdminSession() {
        return issueSession(null, "admin", "", "admin", isDefaultPassword());
    }

    private AuthResult issueUserSession(AppUser user) {
        return issueSession(user.getId(), user.getUsername(), user.getEmail(), roleOf(user), false);
    }

    private AuthResult issueSession(Long userId, String username, String email, String role, boolean defaultPassword) {
        cleanupExpiredSessions();
        String token = newToken();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusHours(sessionHours);
        AppSession session = new AppSession();
        session.setTokenHash(hashToken(token));
        session.setUserId(userId);
        session.setUsername(username == null ? "" : username);
        session.setEmail(email == null ? "" : email);
        session.setRole(role);
        session.setCreatedAt(now);
        session.setExpiresAt(expiresAt);
        sessions.insert(session);
        return new AuthResult(
                token,
                session.getUsername(),
                session.getEmail(),
                "admin".equals(role),
                defaultPassword,
                role,
                expiresAt
        );
    }

    private void cleanupExpiredSessions() {
        sessions.delete(new LambdaQueryWrapper<AppSession>().lt(AppSession::getExpiresAt, LocalDateTime.now()));
    }

    private void deleteSessionsForUser(Long userId) {
        if (userId == null) return;
        sessions.delete(new LambdaQueryWrapper<AppSession>().eq(AppSession::getUserId, userId));
    }

    private void deleteAdminSessions(String keepTokenHash) {
        LambdaQueryWrapper<AppSession> wrapper = new LambdaQueryWrapper<AppSession>()
                .eq(AppSession::getRole, "admin");
        if (keepTokenHash != null) wrapper.ne(AppSession::getTokenHash, keepTokenHash);
        sessions.delete(wrapper);
    }

    private void logoutByHash(String tokenHash) {
        if (tokenHash != null) sessions.deleteById(tokenHash);
    }

    private boolean allowResetRequest(String mail) {
        AttemptWindow window = resetRequests.computeIfAbsent(mail, key -> new AttemptWindow());
        synchronized (window) {
            Instant now = Instant.now();
            if (window.resetAt == null || now.isAfter(window.resetAt)) {
                window.count = 0;
                window.resetAt = now.plus(10, ChronoUnit.MINUTES);
            }
            window.count += 1;
            return window.count <= 3;
        }
    }

    private AppUser findUser(String account) {
        AppUser byName = findUserByName(account);
        if (byName != null) return byName;
        return findUserByEmail(account.toLowerCase(Locale.ROOT));
    }

    private AppUser findUserByName(String username) {
        return users.selectOne(new LambdaQueryWrapper<AppUser>()
                .eq(AppUser::getUsername, username)
                .last("LIMIT 1"));
    }

    private AppUser findUserByEmail(String email) {
        return users.selectOne(new LambdaQueryWrapper<AppUser>()
                .eq(AppUser::getEmail, email)
                .last("LIMIT 1"));
    }

    private boolean verify(String password) {
        if (password == null || password.isBlank()) return false;
        ensureLoaded();
        if (!passwordHash.isBlank()) return PasswordHasher.matches(password, passwordHash);
        return constantEquals(configuredPassword, password);
    }

    private void ensureLoaded() {
        if (loaded) return;
        synchronized (this) {
            if (loaded) return;
            AppSetting setting = settings.selectById(PASSWORD_SETTING_KEY);
            this.passwordHash = setting == null || setting.getSettingValue() == null
                    ? ""
                    : setting.getSettingValue().trim();
            this.loaded = true;
        }
    }

    private void upsertSetting(String key, String value) {
        AppSetting existing = settings.selectById(key);
        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            AppSetting row = new AppSetting();
            row.setSettingKey(key);
            row.setSettingValue(value);
            row.setUpdatedAt(now);
            settings.insert(row);
            return;
        }
        existing.setSettingValue(value);
        existing.setUpdatedAt(now);
        settings.updateById(existing);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isAdminAccount(String account) {
        return "admin".equalsIgnoreCase(account) || "管理员".equals(account);
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("会话 token 计算失败", e);
        }
    }

    private static boolean constantEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    /** 登录成功的结果。{@code admin=true} 表示管理员；{@code defaultPassword} 表示仍在用默认密码。 */
    public record AuthResult(
            String token,
            String username,
            String email,
            boolean admin,
            boolean defaultPassword,
            String role,
            LocalDateTime expiresAt
    ) {
    }

    private static final class ResetCode {
        private final String code;
        private final Instant expiresAt;
        private final AtomicInteger attempts = new AtomicInteger();

        private ResetCode(String code, Instant expiresAt) {
            this.code = code;
            this.expiresAt = expiresAt;
        }
    }

    private static final class AttemptWindow {
        private int count;
        private Instant resetAt;
    }

    /** 找回密码结果。{@code visibleCode} 仅在本地显式开启时返回给前端。 */
    public record ResetRequest(String code, String visibleCode, String message) {
    }
}
