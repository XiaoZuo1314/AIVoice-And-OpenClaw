package com.cloudzao.aivoice.user.service;

/**
 * 检查 Relay 上是否存在已认证的 Bridge WebSocket（按外部 deviceId 路由键）。
 */
public interface DeviceOnlineChecker {

    boolean isDeviceOnline(String deviceId);
}
