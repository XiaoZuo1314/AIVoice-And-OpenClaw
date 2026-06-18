package com.cloudzao.aivoice.user.auth;

import com.cloudzao.aivoice.common.web.ApiResponse;
import com.cloudzao.aivoice.common.web.ApiResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 401 入口：未携带或携带无效的 JWT 时输出统一 {@link ApiResponse} JSON。
 */
@Component
@RequiredArgsConstructor
public class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ApiResponseWriter apiResponseWriter;

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        apiResponseWriter.write(
                response,
                HttpStatus.UNAUTHORIZED,
                ApiResponse.fail(HttpStatus.UNAUTHORIZED.value(), "未认证或登录已失效，请重新登录"));
    }
}
