package com.ragmonitor.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 登录会话。
 *
 * <p>数据库里只保存 token 的 SHA-256，不保存明文 token；服务重启后会话仍然有效。
 * 旧的单管理员会话 {@code user_id} 为空，{@code role=admin}。</p>
 */
@Data
@TableName("app_session")
public class AppSession {
    @TableId(type = IdType.INPUT)
    private String tokenHash;

    private Long userId;

    private String username;

    private String email;

    private String role;

    private LocalDateTime createdAt;

    private LocalDateTime expiresAt;

    public boolean admin() {
        return "admin".equalsIgnoreCase(role);
    }
}