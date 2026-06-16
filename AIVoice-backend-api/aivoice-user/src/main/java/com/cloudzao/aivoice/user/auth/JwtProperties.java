package com.cloudzao.aivoice.user.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * JWT 鉴权配置：HS256 单密钥，由 {@code aivoice.auth.jwt.*} 注入。
 */
@ConfigurationProperties(prefix = "aivoice.auth.jwt")
public record JwtProperties(
        String secret,
        String issuer,
        Duration expiration
) {
}
