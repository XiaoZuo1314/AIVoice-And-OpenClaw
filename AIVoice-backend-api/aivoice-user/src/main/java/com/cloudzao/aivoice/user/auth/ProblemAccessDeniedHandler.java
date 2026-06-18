package com.cloudzao.aivoice.user.auth;

import com.cloudzao.aivoice.common.web.ApiResponse;
import com.cloudzao.aivoice.common.web.ApiResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 403 入口：已认证但无权限时输出统一 {@link ApiResponse} JSON。
 */
@Component
@RequiredArgsConstructor
public class ProblemAccessDeniedHandler implements AccessDeniedHandler {

    private final ApiResponseWriter apiResponseWriter;

    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        apiResponseWriter.write(
                response,
                HttpStatus.FORBIDDEN,
                ApiResponse.fail(HttpStatus.FORBIDDEN.value(), "无访问权限"));
    }
}
