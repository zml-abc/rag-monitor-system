package com.ragmonitor.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.model.AppSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;

/**
 * 登录校验拦截器。
 *
 * <p>注册在 {@code WebConfig} 中，作用于 {@code /api/**}，并放行登录、注册、找回密码、
 * 重置密码和健康检查。校验通过后把会话放入 request attribute，供控制器读取角色。</p>
 *
 * <p>普通登录用户可以使用业务接口；用户管理、运行设置写入、知识维护等管理员接口
 * 返回 403。</p>
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {
    public static final String SESSION_ATTRIBUTE = "com.ragmonitor.auth.session";

    private final AuthService authService;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(AuthService authService, ObjectMapper objectMapper) {
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;

        AppSession session = authService.session(authService.tokenFrom(request));
        if (session == null) {
            return reject(response, HttpServletResponse.SC_UNAUTHORIZED, "未登录或登录已过期");
        }
        request.setAttribute(SESSION_ATTRIBUTE, session);

        if (requiresAdmin(request) && !session.admin()) {
            return reject(response, HttpServletResponse.SC_FORBIDDEN, "需要管理员权限");
        }
        return true;
    }

    /** 只读接口普通用户可用；写操作和用户管理需要管理员。 */
    private static boolean requiresAdmin(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        boolean read = "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method);

        if (path.equals("/api/users") || path.startsWith("/api/users/")) return true;
        if (path.equals("/api/settings") || path.startsWith("/api/settings/")) return !read;
        if (path.equals("/api/reload") || path.equals("/api/test-webhook")) return true;
        if (path.equals("/api/wecom") || path.startsWith("/api/wecom/")) return !read;
        if (path.equals("/api/faq") || path.startsWith("/api/faq/")) {
            // 知识库读取和导出允许所有登录用户，新增/修改/删除/批量操作需要管理员。
            return !read && !path.endsWith("/export");
        }
        if (path.equals("/api/entry") || path.startsWith("/api/entry/")) return true;
        return false;
    }

    private boolean reject(HttpServletResponse response, int status, String message) throws Exception {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getWriter(), Map.of("ok", false, "error", message));
        return false;
    }
}
