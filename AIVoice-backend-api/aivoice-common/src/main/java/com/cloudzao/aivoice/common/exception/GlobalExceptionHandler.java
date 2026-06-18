package com.cloudzao.aivoice.common.exception;

import com.cloudzao.aivoice.common.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 * <p>
 * 将各类异常统一转换为 {@link ApiResponse}（{@code application/json}），
 * HTTP 状态码与 body.code 一致，避免向客户端泄漏 stack trace。
 * </p>
 *
 * @author cloudzao
 * @date 2026-06-11
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(OpenClawException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleOpenClaw(OpenClawException ex) {
        BusinessErrorMessages.Resolved resolved = BusinessErrorMessages.resolveOpenClaw(ex);
        HttpStatus mapped = mapUpstreamStatus(ex.getStatus());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("upstreamStatus", ex.getStatus());
        data.put("upstreamBody", ex.getUpstreamBody());
        return ResponseEntity.status(mapped)
                .body(ApiResponse.fail(mapped.value(), resolved.detail(), data));
    }

    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleRestClient(RestClientResponseException ex) {
        HttpStatusCode upstream = ex.getStatusCode();
        HttpStatus mapped = mapUpstreamStatus(upstream.value());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("upstreamStatus", upstream.value());
        data.put("upstreamBody", ex.getResponseBodyAsString());
        return ResponseEntity.status(mapped)
                .body(ApiResponse.fail(mapped.value(), "上游 HTTP 错误：" + upstream.value(), data));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        fe -> fe.getField(),
                        fe -> fe.getDefaultMessage() == null ? "参数无效" : fe.getDefaultMessage(),
                        (a, b) -> a,
                        LinkedHashMap::new));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(HttpStatus.BAD_REQUEST.value(), "请求参数校验失败", fieldErrors));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(HttpStatus.BAD_REQUEST.value(),
                        "请求体格式错误：" + rootCauseMessage(ex)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException ex) {
        BusinessErrorMessages.Resolved resolved = BusinessErrorMessages.resolveIllegalArgument(ex);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(HttpStatus.BAD_REQUEST.value(), resolved.detail()));
    }

    /**
     * 登录失败 / JWT 解析失败 / 其它 Spring Security 鉴权异常 → 401。
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException ex) {
        String code = extractAuthErrorCode(ex);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.fail(HttpStatus.UNAUTHORIZED.value(), authMessageFor(code)));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.fail(HttpStatus.FORBIDDEN.value(), "无访问权限"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnknown(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {}", request.getRequestURI(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.fail(HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务器内部错误"));
    }

    private String rootCauseMessage(Throwable ex) {
        Throwable cause = ex;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? "JSON 格式错误" : cause.getMessage();
    }

    private String extractAuthErrorCode(AuthenticationException ex) {
        try {
            var method = ex.getClass().getMethod("getCode");
            Object code = method.invoke(ex);
            if (code instanceof String s && !s.isBlank()) {
                return s;
            }
        } catch (ReflectiveOperationException ignore) {
            // fallthrough
        }
        return "UNAUTHORIZED";
    }

    private String authMessageFor(String code) {
        return switch (code) {
            case "INVALID_CREDENTIALS" -> "用户名或密码错误";
            case "INVALID_TOKEN" -> "Token 无效或已过期，请重新登录";
            case "ADMIN_NOT_CONFIGURED" -> "管理员凭证未配置，请联系系统管理员";
            default -> "认证失败";
        };
    }

    private HttpStatus mapUpstreamStatus(int upstream) {
        if (upstream == 401 || upstream == 403) {
            return HttpStatus.BAD_GATEWAY;
        }
        if (upstream == 404) {
            return HttpStatus.BAD_GATEWAY;
        }
        if (upstream == 503 || upstream == 504) {
            return HttpStatus.SERVICE_UNAVAILABLE;
        }
        if (upstream >= 500) {
            return HttpStatus.BAD_GATEWAY;
        }
        if (upstream >= 400) {
            return HttpStatus.BAD_REQUEST;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }
}
