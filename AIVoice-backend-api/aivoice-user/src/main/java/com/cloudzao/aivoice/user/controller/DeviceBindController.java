package com.cloudzao.aivoice.user.controller;

import com.cloudzao.aivoice.user.controller.dto.BindAndProvisionRequest;
import com.cloudzao.aivoice.user.controller.dto.BindAndProvisionResponse;
import com.cloudzao.aivoice.user.service.DeviceBindResult;
import com.cloudzao.aivoice.user.service.DeviceBindService;
import com.cloudzao.aivoice.user.wechat.WeChatAuthClient;
import com.cloudzao.aivoice.user.wechat.WeChatSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 小程序 C 端设备绑定与 Bridge API Key 配发（微信 code + 硬件 MAC）。
 */
@RestController
@RequestMapping("/api/v1/devices")
@RequiredArgsConstructor
@Validated
@Tag(name = "Devices", description = "小程序 C 端设备绑定与 Bridge 安装命令")
public class DeviceBindController {

    private final WeChatAuthClient weChatAuthClient;
    private final DeviceBindService deviceBindService;

    @Operation(summary = "微信 code + MAC 绑定设备并配发 API Key",
            description = """
                    小程序在用户完成硬件绑定后调用。后端向微信 code2session 校验身份，
                    将 MAC 规范化为 SN-{12位HEX}，绑定 user/device 并按需签发 apiKey。
                    若该 device 已有 active key，则不轮换，apiKey 为空、hasActiveKey=true。
                    """)
    @PostMapping("/bind-and-provision")
    public ResponseEntity<BindAndProvisionResponse> bindAndProvision(
            @Valid @RequestBody BindAndProvisionRequest request) {
        WeChatSession session = weChatAuthClient.code2Session(request.code());
        DeviceBindResult result = deviceBindService.bindAndProvision(
                session.openid(), session.unionid(), request.mac());
        return ResponseEntity.ok(toResponse(result));
    }

    @Operation(summary = "微信 code + MAC 重置 API Key 并返回新安装命令",
            description = "用户主动重置密钥；始终轮换 apiKey 并返回完整安装命令。")
    @PostMapping("/reset-key")
    public ResponseEntity<BindAndProvisionResponse> resetKey(
            @Valid @RequestBody BindAndProvisionRequest request) {
        WeChatSession session = weChatAuthClient.code2Session(request.code());
        DeviceBindResult result = deviceBindService.resetKey(
                session.openid(), session.unionid(), request.mac());
        return ResponseEntity.ok(toResponse(result));
    }

    private static BindAndProvisionResponse toResponse(DeviceBindResult result) {
        return new BindAndProvisionResponse(
                result.userId(),
                result.deviceId(),
                result.mac(),
                result.apiKey(),
                result.keyPrefix(),
                result.hasActiveKey(),
                result.installCommandLinux(),
                result.installCommandWindows());
    }
}
