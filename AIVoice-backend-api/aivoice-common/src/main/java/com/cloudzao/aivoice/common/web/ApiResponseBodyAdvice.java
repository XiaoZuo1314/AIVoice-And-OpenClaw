package com.cloudzao.aivoice.common.web;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 自动将 Controller 成功响应封装为 {@link ApiResponse}。
 * <p>
 * 仅作用于 agent / user 的 REST Controller；已是 ApiResponse 或 SSE 流式响应不重复封装。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@RestControllerAdvice(basePackages = {
        "com.cloudzao.aivoice.agent.controller",
        "com.cloudzao.aivoice.user.controller"
})
public class ApiResponseBodyAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(
            @NonNull MethodParameter returnType,
            @NonNull Class<? extends HttpMessageConverter<?>> converterType) {
        Class<?> type = returnType.getParameterType();
        return type != SseEmitter.class;
    }

    @Override
    public Object beforeBodyWrite(
            @Nullable Object body,
            @NonNull MethodParameter returnType,
            @NonNull MediaType selectedContentType,
            @NonNull Class<? extends HttpMessageConverter<?>> selectedConverterType,
            @NonNull ServerHttpRequest request,
            @NonNull ServerHttpResponse response) {
        if (!isApiPath(request)) {
            return body;
        }
        if (body instanceof ApiResponse<?>) {
            return body;
        }
        if (response instanceof ServletServerHttpResponse servletResponse) {
            int status = servletResponse.getServletResponse().getStatus();
            if (status == HttpStatus.NO_CONTENT.value()) {
                servletResponse.getServletResponse().setStatus(HttpStatus.OK.value());
                return ApiResponse.success(ApiResponse.DELETE_SUCCESS_MESSAGE, null);
            }
        }
        if (body == null) {
            return ApiResponse.success(null);
        }
        return ApiResponse.success(body);
    }

    private static boolean isApiPath(ServerHttpRequest request) {
        String path = request.getURI().getPath();
        return path != null && path.startsWith("/api/v1/");
    }
}
