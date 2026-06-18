package com.cloudzao.aivoice.user.controller.dto;

/**
 * @param deviceId   被操作的设备
 * @param revokedKeys 实际撤销的 active key 数量；0 表示该 device 当前无 active key
 */
public record RevokeDeviceKeyResponse(String deviceId, int revokedKeys) {
}
