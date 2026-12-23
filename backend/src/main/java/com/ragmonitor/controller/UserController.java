package com.ragmonitor.controller;

import com.ragmonitor.auth.AuthInterceptor;
import com.ragmonitor.auth.AuthService;
import com.ragmonitor.model.AppSession;
import com.ragmonitor.model.AppUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 当前账号与用户管理接口。
 *
 * <p>{@code /api/account/**} 面向所有登录用户；{@code /api/users/**} 由
 * {@code AuthInterceptor} 限制为管理员。</p>
 */
@RestController
@RequestMapping("/api")
public class UserController {
    private final AuthService authService;

    public UserController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/account")
    public Map<String, Object> account(HttpServletRequest request) {
        AppSession session = session(request);
        if (session == null) throw new IllegalArgumentException("未登录");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("user", sessionUser(session));
        result.put("expires_at", session.getExpiresAt() == null ? "" : session.getExpiresAt().toString());
        return result;
    }

    @PostMapping("/account/password")
    public Map<String, Object> changePassword(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        AppSession session = session(request);
        if (session == null) throw new IllegalArgumentException("未登录");
        AuthService.AuthResult result = authService.changeOwnPassword(
                session,
                text(body.get("old_password")),
                text(body.get("new_password"))
        );
        Map<String, Object> account = new LinkedHashMap<>();
        account.put("username", result.username());
        account.put("email", result.email());
        account.put("admin", result.admin());
        account.put("role", result.role());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("message", "密码已修改，后续请求请使用新 token。");
        response.put("token", result.token());
        response.put("expires_at", result.expiresAt().toString());
        response.put("user", account);
        return response;
    }

    @GetMapping("/users")
    public Map<String, Object> list() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AppUser user : authService.listUsers()) rows.add(userRow(user));
        return Map.of("ok", true, "users", rows);
    }

    @PostMapping("/users/{id}/role")
    public Map<String, Object> updateRole(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        authService.updateRole(id, text(body.get("role")));
        return Map.of("ok", true, "message", "角色已更新，该账号需要重新登录");
    }

    @PostMapping("/users/{id}/status")
    public Map<String, Object> updateStatus(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        authService.updateStatus(id, text(body.get("status")));
        return Map.of("ok", true, "message", "状态已更新");
    }

    @PostMapping("/users/{id}/password")
    public Map<String, Object> resetPassword(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        authService.adminResetPassword(id, text(body.get("password")));
        return Map.of("ok", true, "message", "密码已重置，该账号需要重新登录");
    }

    @DeleteMapping("/users/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        authService.deleteUser(id);
        return Map.of("ok", true, "message", "账号已删除");
    }

    private static AppSession session(HttpServletRequest request) {
        Object value = request.getAttribute(AuthInterceptor.SESSION_ATTRIBUTE);
        return value instanceof AppSession session ? session : null;
    }

    private static Map<String, Object> sessionUser(AppSession session) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", session.getUserId());
        user.put("username", session.getUsername());
        user.put("email", session.getEmail());
        user.put("admin", session.admin());
        user.put("role", session.getRole());
        return user;
    }

    private static Map<String, Object> userRow(AppUser user) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", user.getId());
        row.put("username", user.getUsername());
        row.put("email", user.getEmail());
        row.put("role", AuthService.roleOf(user));
        row.put("admin", "admin".equals(AuthService.roleOf(user)));
        row.put("status", AuthService.isActive(user) ? "active" : "disabled");
        row.put("created_at", user.getCreatedAt() == null ? null : user.getCreatedAt().toString());
        row.put("last_login_at", user.getLastLoginAt() == null ? null : user.getLastLoginAt().toString());
        return row;
    }

    private static String text(Object value) {
        if (value == null) return "";
        String text = String.valueOf(value);
        if ("null".equalsIgnoreCase(text)) return "";
        return text.trim();
    }
}