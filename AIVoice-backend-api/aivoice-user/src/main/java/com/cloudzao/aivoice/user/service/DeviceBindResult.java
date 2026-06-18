package com.cloudzao.aivoice.user.service;

import java.util.UUID;

/**
 * C 端 bind-and-provision / reset-key 业务结果。
 */
public record DeviceBindResult(
        UUID userId,
        String deviceId,
        String mac,
        String apiKey,
        String keyPrefix,
        boolean hasActiveKey,
        String installCommandLinux,
        String installCommandWindows
) {
    public static DeviceBindResult withNewKey(
            UUID userId,
            String deviceId,
            String mac,
            String apiKey,
            String keyPrefix,
            String installLinux,
            String installWindows) {
        return new DeviceBindResult(
                userId, deviceId, mac, apiKey, keyPrefix, true, installLinux, installWindows);
    }

    public static DeviceBindResult existingKeyOnly(
            UUID userId, String deviceId, String mac, String keyPrefix) {
        return new DeviceBindResult(
                userId, deviceId, mac, null, keyPrefix, true, null, null);
    }
}
