package com.cloudzao.aivoice.common.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 * <p>
 * 将各类异常统一转换为 RFC 7807 {@link ProblemDetail}（{@code application/problem+json}），
 * 避免向客户端泄漏 stack trace 与内部实现细节，符合架构文档 6.2 节安全策略。
 * </p>
 *
 * @author cloudzao
 * @date 2026-06-11
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(OpenClawException.class)
    public ProblemDetail handleOpenClaw(OpenClawException ex, HttpServletRequest request) {
        HttpStatus mapped = mapUpstreamStatus(ex.getStatus());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(mapped,
                "上游 OpenClaw 返回状态 " + ex.getStatus());
        problem.setTitle("OpenClaw Upstream Error");
        problem.setType(URI.create("https://aivoice.cloudzao.com/errors/openclaw-upstream"));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("upstreamStatus", ex.getStatus());
        problem.setProperty("upstreamBody", ex.getUpstreamBody());
        return problem;
    }

    @ExceptionHandler(RestClientResponseException.class)
    public ProblemDetail handleRestClient(RestClientResponseException ex, HttpServletRequest request) {
        HttpStatusCode upstream = ex.getStatusCode();
        HttpStatus mapped = mapUpstreamStatus(upstream.value());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(mapped,
                "上游 HTTP 错误：" + upstream.value());
        problem.setTitle("Upstream HTTP Error");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("upstreamStatus", upstream.value());
        problem.setProperty("upstreamBody", ex.getResponseBodyAsString());
        return problem;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        fe -> fe.getField(),
                        fe -> fe.getDefaultMessage() == null ? "参数无效" : fe.getDefaultMessage(),
                        (a, b) -> a,
                        LinkedHashMap::new));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "请求参数校验失败");
        problem.setTitle("Validation Failed");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("fieldErrors", fieldErrors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleNotReadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "请求体格式错误：" + rootCauseMessage(ex));
        problem.setTitle("Malformed Request");
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                ex.getMessage() == null ? "请求参数错误" : ex.getMessage());
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    /**
     * 登录失败 / JWT 解析失败 / 其它 Spring Security 鉴权异常 → 401 RFC7807。
     * <p>{@code JwtAuthException} 继承 {@link AuthenticationException}，由本处理器统一接管。
     * 若是从 Filter 链抛出的异常，会先由 {@code ProblemAuthenticationEntryPoint} 截获，不会走到这里。</p>
     */
    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        String code = extractAuthErrorCode(ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                authMessageFor(code));
        problem.setTitle("UNAUTHORIZED");
        problem.setType(URI.create("https://aivoice.cloudzao.com/errors/unauthorized"));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", code);
        return problem;
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                "无访问权限");
        problem.setTitle("FORBIDDEN");
        problem.setType(URI.create("https://aivoice.cloudzao.com/errors/forbidden"));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", "FORBIDDEN");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnknown(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {}", request.getRequestURI(), ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "服务器内部错误");
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    private String rootCauseMessage(Throwable ex) {
        Throwable cause = ex;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? "JSON 格式错误" : cause.getMessage();
    }

    /**
     * 优先取 {@code JwtAuthException.code}，否则用类简单名兜底；不直接 import JwtAuthException
     * 是为了避免 aivoice-common 反向依赖 aivoice-user。
     */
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

    /**
     * 根据机器可读的 code 返回中文 detail，避免直接用上游英文 message 造成中英混排。
     */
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
