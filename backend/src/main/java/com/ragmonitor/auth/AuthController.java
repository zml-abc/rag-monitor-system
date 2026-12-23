package com.ragmonitor.auth;

import com.ragmonitor.model.AppSession;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, Object> body) {
        String account = text(body.get("account"));
        String password = text(body.get("password"));
        AuthService.AuthResult result = authService.login(account, password);
        if (result == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("ok", false, "error", "账号或密码不正确"));
        }
        return ResponseEntity.ok(payload(result));
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody Map<String, Object> body) {
        AuthService.AuthResult result = authService.register(
                text(body.get("username")),
                text(body.get("email")),
                text(body.get("password"))
        );
        return payload(result);
    }

    @PostMapping("/forgot-password")
    public Map<String, Object> forgotPassword(@RequestBody Map<String, Object> body) {
        String email = text(body.get("email"));
        AuthService.ResetRequest reset = authService.requestReset(email);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("email", email.trim().toLowerCase());
        result.put("code", reset.visibleCode());
        result.put("expires_in", 600);
        result.put("message", reset.message());
        return result;
    }

    @PostMapping("/reset-password")
    public Map<String, Object> resetPassword(@RequestBody Map<String, Object> body) {
        authService.resetPassword(
                text(body.get("email")),
                text(body.get("code")),
                text(body.get("password"))
        );
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("message", "密码已重置，请用新密码登录。");
        return result;
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        authService.logout(authService.tokenFrom(request));
        return Map.of("ok", true);
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        AppSession session = authService.session(authService.tokenFrom(request));
        if (session == null) return Map.of("authed", false);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("authed", true);
        result.put("expires_at", session.getExpiresAt().toString());
        result.put("user", userPayload(session.getUsername(), session.getEmail(), session.admin(), session.getRole()));
        return result;
    }

    @GetMapping("/capabilities")
    public Map<String, Object> capabilities() {
        return Map.of(
                "ok", true,
                "dry_run", true,
                "stats_windows", true,
                "entry_category", true,
                "monitor", true
        );
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("ok", true, "time", java.time.LocalDateTime.now().toString(), "version", "1.0.0");
    }

    private static Map<String, Object> payload(AuthService.AuthResult result) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("token", result.token());
        body.put("default_password", result.defaultPassword());
        body.put("expires_at", result.expiresAt().toString());
        body.put("user", userPayload(result.username(), result.email(), result.admin(), result.role()));
        return body;
    }

    private static Map<String, Object> userPayload(String username, String email, boolean admin, String role) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("username", username);
        user.put("email", email);
        user.put("admin", admin);
        user.put("role", role);
        return user;
    }

    private static String text(Object value) {
        if (value == null) return "";
        String text = String.valueOf(value);
        if ("null".equalsIgnoreCase(text)) return "";
        return text.trim();
    }
}
