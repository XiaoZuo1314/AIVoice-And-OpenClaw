package com.cloudzao.aivoice.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.entity.AivoiceUser;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
import com.cloudzao.aivoice.user.mapper.BridgeDeviceMapper;
import com.cloudzao.aivoice.user.util.DeviceIdNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * 微信小程序 C 端：code 验微信身份 + MAC 绑定 device + 按需签发 apiKey。
 */
@Service
@RequiredArgsConstructor
public class DeviceBindService {

    private final AivoiceUserService userService;
    private final ApiKeyService apiKeyService;
    private final BridgeDeviceMapper deviceMapper;
    private final BridgeInstallCommandBuilder installCommandBuilder;

    @Transactional
    public DeviceBindResult bindAndProvision(String openid, String unionid, String mac) {
        String deviceId = DeviceIdNormalizer.macToDeviceId(mac);
        String displayMac = DeviceIdNormalizer.formatMacForDisplay(mac);
        AivoiceUser user = userService.findOrCreateByOpenId(openid, unionid);
        ensureDeviceBoundToUser(user.getId(), deviceId, displayMac);

        if (apiKeyService.hasActiveKey(deviceId)) {
            String keyPrefix = apiKeyService.findActiveKeyPrefix(deviceId).orElse(null);
            return DeviceBindResult.existingKeyOnly(user.getId(), deviceId, displayMac, keyPrefix);
        }

        ApiKeyService.CreatedApiKey created = apiKeyService.issueKeyForBoundDevice(user.getId(), deviceId);
        return DeviceBindResult.withNewKey(
                user.getId(),
                deviceId,
                displayMac,
                created.apiKey(),
                created.keyPrefix(),
                installCommandBuilder.linuxCommand(created.apiKey(), deviceId),
                installCommandBuilder.windowsCommand(created.apiKey(), deviceId));
    }

    @Transactional
    public DeviceBindResult resetKey(String openid, String unionid, String mac) {
        String deviceId = DeviceIdNormalizer.macToDeviceId(mac);
        String displayMac = DeviceIdNormalizer.formatMacForDisplay(mac);
        AivoiceUser user = userService.findOrCreateByOpenId(openid, unionid);
        BridgeDevice device = requireDeviceOwnedByUser(deviceId, user.getId());

        ApiKeyService.CreatedApiKey created = apiKeyService.resetKeyByDevice(device.getDeviceId());
        return DeviceBindResult.withNewKey(
                user.getId(),
                deviceId,
                displayMac,
                created.apiKey(),
                created.keyPrefix(),
                installCommandBuilder.linuxCommand(created.apiKey(), deviceId),
                installCommandBuilder.windowsCommand(created.apiKey(), deviceId));
    }

    private void ensureDeviceBoundToUser(UUID userId, String deviceId, String displayMac) {
        BridgeDevice existing = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, deviceId));
        if (existing == null) {
            deviceMapper.insert(BridgeDevice.forWeChatBoundDevice(userId, deviceId, displayMac));
            return;
        }
        if (!existing.getUserId().equals(userId)) {
            throw new DeviceBindException("DEVICE_ALREADY_BOUND", "该设备已绑定其他用户");
        }
        if (existing.getMac() == null || !existing.getMac().equals(displayMac)) {
            existing.setMac(displayMac);
            deviceMapper.updateById(existing);
        }
    }

    private BridgeDevice requireDeviceOwnedByUser(String deviceId, UUID userId) {
        BridgeDevice existing = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, deviceId));
        if (existing == null) {
            throw new DeviceBindException("DEVICE_NOT_BOUND", "设备尚未绑定，请先调用 bind-and-provision");
        }
        if (!existing.getUserId().equals(userId)) {
            throw new DeviceBindException("DEVICE_ALREADY_BOUND", "该设备已绑定其他用户");
        }
        return existing;
    }
}
