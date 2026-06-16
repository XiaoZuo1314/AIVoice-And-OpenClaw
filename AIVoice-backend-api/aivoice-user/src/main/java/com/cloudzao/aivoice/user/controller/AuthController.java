package com.cloudzao.aivoice.user.controller;

import com.cloudzao.aivoice.user.auth.AdminCredentialsProperties;
import com.cloudzao.aivoice.user.auth.JwtAuthException;
import com.cloudzao.aivoice.user.auth.JwtTokenService;
import com.cloudzao.aivoice.user.controller.dto.LoginRequest;
import com.cloudzao.aivoice.user.controller.dto.LoginResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * 登录端点。比对 admin 凭证后签发 JWT；密码比较使用 {@link MessageDigest#isEqual} 防时序。
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "管理员登录与 Token 签发")
public class AuthController {

    private final AdminCredentialsProperties admin;
    private final JwtTokenService jwtTokenService;

    @Operation(summary = "管理员登录，签发 JWT")
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        if (!StringUtils.hasText(admin.username()) || !StringUtils.hasText(admin.password())) {
            throw new JwtAuthException("ADMIN_NOT_CONFIGURED",
                    "admin credentials are not configured");
        }
        boolean userMatch = constantTimeEquals(admin.username(), request.username());
        boolean passMatch = constantTimeEquals(admin.password(), request.password());
        if (!userMatch || !passMatch) {
            throw new JwtAuthException("INVALID_CREDENTIALS", "username or password is incorrect");
        }
        String token = jwtTokenService.issue(admin.username(), List.of("ADMIN"));
        return ResponseEntity.ok(new LoginResponse(
                "Bearer",
                token,
                jwtTokenService.getExpiration().getSeconds()));
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        byte[] a = expected.getBytes(StandardCharsets.UTF_8);
        byte[] b = actual.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }
}
