package com.cloudzao.aivoice.user.service;

import java.util.UUID;

public record HelloAuthResult(HelloAuthStatus status, UUID userId, String deviceId) {

    public static HelloAuthResult ok(UUID userId, String deviceId) {
        return new HelloAuthResult(HelloAuthStatus.OK, userId, deviceId);
    }

    public static HelloAuthResult fail(HelloAuthStatus status) {
        return new HelloAuthResult(status, null, null);
    }

    public boolean isOk() {
        return status == HelloAuthStatus.OK;
    }
}
