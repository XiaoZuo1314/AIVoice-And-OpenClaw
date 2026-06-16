package com.cloudzao.aivoice.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.domain.DeviceStatus;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
import com.cloudzao.aivoice.user.mapper.BridgeDeviceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BridgeDeviceService {

    private final BridgeDeviceMapper deviceMapper;

    public Optional<BridgeDevice> findActiveByDeviceId(String deviceId) {
        if (!StringUtils.hasText(deviceId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, deviceId.trim())
                        .eq(BridgeDevice::getStatus, DeviceStatus.active)));
    }

    @Transactional
    public void bindOnHello(UUID userId, String deviceId) {
        if (!StringUtils.hasText(deviceId)) {
            throw new DeviceBindingException("DEVICE_ID_REQUIRED");
        }
        String normalized = deviceId.trim();
        BridgeDevice existing = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, normalized));
        if (existing == null) {
            throw new DeviceBindingException("DEVICE_NOT_FOUND");
        }
        if (!existing.getUserId().equals(userId)) {
            throw new DeviceBindingException("DEVICE_BOUND_TO_OTHER_USER");
        }
        if (existing.getStatus() == DeviceStatus.revoked) {
            existing.setStatus(DeviceStatus.active);
        }
        existing.setLastSeenAt(LocalDateTime.now());
        deviceMapper.updateById(existing);
    }

    public static class DeviceBindingException extends RuntimeException {
        public DeviceBindingException(String message) {
            super(message);
        }
    }
}
