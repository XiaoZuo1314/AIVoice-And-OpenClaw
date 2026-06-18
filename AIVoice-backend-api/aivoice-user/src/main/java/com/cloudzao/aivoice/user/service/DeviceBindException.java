package com.cloudzao.aivoice.user.service;

/**
 * C 端设备绑定业务异常（如 device 已属其他用户）。
 */
public class DeviceBindException extends RuntimeException {

    private final String code;

    public DeviceBindException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
