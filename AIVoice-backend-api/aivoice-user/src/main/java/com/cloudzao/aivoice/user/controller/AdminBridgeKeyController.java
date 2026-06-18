package com.cloudzao.aivoice.user.controller;

import com.cloudzao.aivoice.user.controller.dto.ProvisionDeviceRequest;
import com.cloudzao.aivoice.user.controller.dto.ProvisionDeviceResponse;
import com.cloudzao.aivoice.user.controller.dto.RevokeDeviceKeyResponse;
import com.cloudzao.aivoice.user.service.ApiKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin 端的 API Key 管理。v1.8 起 key 升级为 <b>device 级凭证</b>（方案 C），
 * 所有端点均按 deviceId 操作；按 userId 的旧端点已删除。
 */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Admin", description = "管理接口（需要 Bearer JWT；登录走 POST /api/v1/auth/login）")
public class AdminBridgeKeyController {

    private final ApiKeyService apiKeyService;

    @Operation(summary = "按 deviceId 配发 API Key（幂等，每次轮换；不存在则自动建 user/device）")
    @PostMapping("/devices/provision")
    public ResponseEntity<ProvisionDeviceResponse> provisionDevice(
            @RequestBody ProvisionDeviceRequest request) {
        if (request == null || request.deviceId() == null || request.deviceId().isBlank()) {
            throw new IllegalArgumentException("deviceId 不能为空");
        }
        String deviceId = request.deviceId().trim();
        ApiKeyService.CreatedApiKey created = apiKeyService.provisionDevice(deviceId);
        return ResponseEntity.ok(new ProvisionDeviceResponse(
                created.userId(),
                deviceId,
                created.apiKey(),
                created.keyPrefix(),
                created.createdAt()));
    }

    @Operation(summary = "按 deviceId 重置 API Key（device 必须已存在）")
    @PostMapping("/devices/{deviceId}/reset")
    public ResponseEntity<ProvisionDeviceResponse> resetByDevice(@PathVariable String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            throw new IllegalArgumentException("deviceId 不能为空");
        }
        ApiKeyService.CreatedApiKey created = apiKeyService.resetKeyByDevice(deviceId.trim());
        return ResponseEntity.ok(new ProvisionDeviceResponse(
                created.userId(),
                deviceId.trim(),
                created.apiKey(),
                created.keyPrefix(),
                created.createdAt()));
    }

    @Operation(summary = "按 deviceId 仅撤销 active key，不签发新 key（封禁场景）")
    @PostMapping("/devices/{deviceId}/revoke")
    public ResponseEntity<RevokeDeviceKeyResponse> revokeByDevice(@PathVariable String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            throw new IllegalArgumentException("deviceId 不能为空");
        }
        int revoked = apiKeyService.revokeKeysByDevice(deviceId.trim());
        return ResponseEntity.ok(new RevokeDeviceKeyResponse(deviceId.trim(), revoked));
    }
}
