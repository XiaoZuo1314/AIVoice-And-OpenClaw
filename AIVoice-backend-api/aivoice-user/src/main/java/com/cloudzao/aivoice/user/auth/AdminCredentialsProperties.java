package com.cloudzao.aivoice.user.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 管理员登录凭证。来源 {@code aivoice.auth.admin.*}。
 * 当前最小化实现：明文密码；后续可平滑替换为 bcrypt + DB。
 */
@ConfigurationProperties(prefix = "aivoice.auth.admin")
public record AdminCredentialsProperties(
        String username,
        String password
) {
}
