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

    /**
     * @deprecated v1.8 后 hello 鉴权改走 {@code ApiKeyService.resolveUserIdByDevice}
     *             一次联合校，不再需要"先 resolve userId 再校 device 归属"两段式。
     *             新代码请直接调 {@link #touchLastSeen(String)}。
     *             本方法暂时保留以兼容历史测试，未来版本将移除。
     */
    @Deprecated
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

    /**
     * 刷新 device 的 last_seen_at（Bridge hello 鉴权通过后调用）。
     *
     * <p>v1.8 起 hello 鉴权由 {@code ApiKeyService.resolveUserIdByDevice} 一次联合校负责，
     * 校验通过即代表 deviceId 已存在、状态有效、归属 userId 一致，本方法只需刷新 last_seen。</p>
     */
    @Transactional
    public void touchLastSeen(String deviceId) {
        if (!StringUtils.hasText(deviceId)) {
            return;
        }
        BridgeDevice existing = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, deviceId.trim()));
        if (existing == null) {
            return;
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
