package com.cloudzao.aivoice.user.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * HS256 JWT 签发与解析。secret 必须 ≥ 32 bytes，否则启动 fail-fast。
 */
@Service
public class JwtTokenService {

    private static final int MIN_SECRET_BYTES = 32;
    private static final Duration DEFAULT_EXPIRATION = Duration.ofHours(24);

    private final JwtProperties properties;
    private final SecretKey secretKey;
    private final JwtParser parser;
    private final Duration expiration;
    private final String issuer;

    public JwtTokenService(JwtProperties properties) {
        this.properties = properties;
        if (!StringUtils.hasText(properties.secret())) {
            throw new IllegalStateException("aivoice.auth.jwt.secret must not be blank");
        }
        byte[] secretBytes = properties.secret().getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "aivoice.auth.jwt.secret must be at least " + MIN_SECRET_BYTES + " bytes (UTF-8); got "
                            + secretBytes.length);
        }
        this.secretKey = Keys.hmacShaKeyFor(secretBytes);
        this.issuer = StringUtils.hasText(properties.issuer()) ? properties.issuer() : "aivoice";
        this.expiration = properties.expiration() != null && !properties.expiration().isZero()
                ? properties.expiration()
                : DEFAULT_EXPIRATION;
        this.parser = Jwts.parser()
                .verifyWith(secretKey)
                .requireIssuer(issuer)
                .build();
    }

    @PostConstruct
    void logReady() {
        // 不打印 secret，仅暴露非敏感配置
    }

    /**
     * 签发 JWT。
     *
     * @param subject 主体（一般是 username）
     * @param roles   授权角色，可空
     * @return 紧凑串
     */
    public String issue(String subject, List<String> roles) {
        Instant now = Instant.now();
        Instant exp = now.plus(expiration);
        return Jwts.builder()
                .subject(subject)
                .issuer(issuer)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .claim("roles", roles == null ? List.of() : roles)
                .signWith(secretKey)
                .compact();
    }

    /**
     * 解析并校验签名 / issuer / 过期。失败抛 {@link JwtAuthException}。
     */
    public Jws<Claims> parse(String token) {
        try {
            return parser.parseSignedClaims(token);
        } catch (JwtException ex) {
            throw new JwtAuthException("INVALID_TOKEN", ex.getMessage(), ex);
        } catch (IllegalArgumentException ex) {
            throw new JwtAuthException("INVALID_TOKEN", "token is empty", ex);
        }
    }

    public Duration getExpiration() {
        return expiration;
    }

    public String getIssuer() {
        return issuer;
    }

    public JwtProperties getProperties() {
        return properties;
    }
}
