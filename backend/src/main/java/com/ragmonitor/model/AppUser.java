package com.ragmonitor.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工作台登录账号。
 *
 * <p>本地部署的账号体系：用户名或邮箱 + PBKDF2 密码哈希。
 * 旧的单管理员密码（app.admin-password / app_setting.admin.password_hash）仍然保留，
 * 账号 {@code admin} 继续使用管理员密码登录。</p>
 */
@Data
@TableName("app_user")
public class AppUser {
    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String email;

    private String passwordHash;

    /** 角色：{@code admin} / {@code user}。旧数据为 null 时按 user 处理。 */
    private String role;

    /** 状态：{@code active} / {@code disabled}。旧数据为 null 时按 active 处理。 */
    private String status;

    /** 最近一次成功登录时间。 */
    private LocalDateTime lastLoginAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
