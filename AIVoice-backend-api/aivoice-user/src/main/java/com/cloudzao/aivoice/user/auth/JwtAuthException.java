package com.cloudzao.aivoice.user.auth;

import org.springframework.security.core.AuthenticationException;

/**
 * JWT 鉴权失败统一异常。继承 {@link AuthenticationException}：
 * <ul>
 *   <li>由 {@link JwtTokenService} 解析失败时抛出，{@link JwtAuthenticationFilter} 捕获后委托 EntryPoint</li>
 *   <li>由 {@code AuthController.login} 在凭证不匹配时抛出，由 {@code GlobalExceptionHandler} 统一转 401 problem+json</li>
 * </ul>
 */
public class JwtAuthException extends AuthenticationException {

    private final String code;

    public JwtAuthException(String code) {
        super(code);
        this.code = code;
    }

    public JwtAuthException(String code, String message) {
        super(message);
        this.code = code;
    }

    public JwtAuthException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
