package com.cloudzao.aivoice.common.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Filter / Security 入口统一写出 {@link ApiResponse} JSON。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Component
@RequiredArgsConstructor
public class ApiResponseWriter {

    private final ObjectMapper objectMapper;

    /**
     * 写出 ApiResponse 并设置 HTTP 状态码。
     *
     * @param response HTTP 响应
     * @param status   HTTP 状态
     * @param body     统一信封
     */
    public void write(HttpServletResponse response, HttpStatus status, ApiResponse<?> body) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
