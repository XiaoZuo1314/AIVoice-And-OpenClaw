package com.cloudzao.aivoice.user.controller;

import com.cloudzao.aivoice.common.web.ApiResponse;
import com.cloudzao.aivoice.user.service.DeviceBindException;
import com.cloudzao.aivoice.user.wechat.WeChatAuthException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * C 端设备绑定与微信鉴权异常 → 统一 {@link ApiResponse} JSON。
 */
@RestControllerAdvice
public class UserExceptionHandler {

    @ExceptionHandler(WeChatAuthException.class)
    public ResponseEntity<ApiResponse<Void>> handleWeChatAuth(WeChatAuthException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case "WECHAT_UNAVAILABLE", "WECHAT_NOT_CONFIGURED" -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.UNAUTHORIZED;
        };
        return ResponseEntity.status(status)
                .body(ApiResponse.fail(status.value(), ex.getMessage()));
    }

    @ExceptionHandler(DeviceBindException.class)
    public ResponseEntity<ApiResponse<Void>> handleDeviceBind(DeviceBindException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case "DEVICE_ALREADY_BOUND" -> HttpStatus.FORBIDDEN;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
                .body(ApiResponse.fail(status.value(), ex.getMessage()));
    }
}
