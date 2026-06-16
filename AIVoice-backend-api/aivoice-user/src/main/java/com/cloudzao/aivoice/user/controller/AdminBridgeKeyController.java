package com.cloudzao.aivoice.user.controller;

import com.cloudzao.aivoice.user.controller.dto.CreateBridgeKeyRequest;
import com.cloudzao.aivoice.user.controller.dto.CreateBridgeKeyResponse;
import com.cloudzao.aivoice.user.controller.dto.ProvisionDeviceRequest;
import com.cloudzao.aivoice.user.controller.dto.ProvisionDeviceResponse;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Admin", description = "管理接口（需要 Bearer JWT；登录走 POST /api/v1/auth/login）")
public class AdminBridgeKeyController {

    private final ApiKeyService apiKeyService;

    @Operation(summary = "创建用户并生成 Bridge API Key")
    @PostMapping("/bridge-keys")
    public ResponseEntity<CreateBridgeKeyResponse> createBridgeKey(
            @RequestBody(required = false) CreateBridgeKeyRequest request) {
        String displayName = request != null && request.displayName() != null
                ? request.displayName()
                : "user";
        ApiKeyService.CreatedApiKey created = apiKeyService.createUserWithKey(displayName);
        return ResponseEntity.ok(new CreateBridgeKeyResponse(
                created.userId(),
                created.apiKey(),
                created.keyPrefix(),
                created.createdAt()));
    }

    @Operation(summary = "重置用户的 Bridge API Key")
    @PostMapping("/bridge-keys/{userId}/reset")
    public ResponseEntity<CreateBridgeKeyResponse> resetBridgeKey(@PathVariable UUID userId) {
        ApiKeyService.CreatedApiKey created = apiKeyService.resetKey(userId);
        return ResponseEntity.ok(new CreateBridgeKeyResponse(
                created.userId(),
                created.apiKey(),
                created.keyPrefix(),
                created.createdAt()));
    }

    @Operation(summary = "按 deviceId 配发 API Key（幂等，每次轮换 key）")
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
}
