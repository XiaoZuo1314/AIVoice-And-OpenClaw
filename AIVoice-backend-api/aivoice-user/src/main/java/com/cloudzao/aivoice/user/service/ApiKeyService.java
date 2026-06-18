package com.cloudzao.aivoice.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.domain.ApiKeyStatus;
import com.cloudzao.aivoice.user.entity.AivoiceUser;
import com.cloudzao.aivoice.user.entity.BridgeApiKey;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
import com.cloudzao.aivoice.user.mapper.AivoiceUserMapper;
import com.cloudzao.aivoice.user.mapper.BridgeApiKeyMapper;
import com.cloudzao.aivoice.user.mapper.BridgeDeviceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Bridge API Key 配发与鉴权服务。
 *
 * <p>v1.8 起 key 升级为 <b>device 级凭证</b>（方案 C）：每条 key 必须明确归属一个 device。
 * 同一 device 同时只允许一把 active key（DB partial unique index + service 兜底）。</p>
 */
@Service
@RequiredArgsConstructor
public class ApiKeyService {

    private static final String KEY_PREFIX = "ock_";
    private static final int KEY_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();
    private final AivoiceUserMapper userMapper;
    private final BridgeApiKeyMapper apiKeyMapper;
    private final BridgeDeviceMapper deviceMapper;

    /**
     * 按外部 deviceId 配发 API Key（幂等，每次轮换 key）。
     *
     * <p>同一 deviceId 多次调用：复用 user/bridge_device 行，<b>仅撤销该 device 名下的</b> active key
     * （不再连带撤销同 user 其它 device 的 key），再为该 device 签发新 key。</p>
     */
    @Transactional
    public CreatedApiKey provisionDevice(String deviceId) {
        UUID userId = findOrCreateUserForDevice(deviceId);
        revokeActiveKeysOfDevice(deviceId);
        return createKeyForDevice(userId, deviceId);
    }

    /**
     * 按 deviceId 重置 API Key：撤销该 device 的 active key（如有）→ 签发新 key。
     * <p>与 {@link #provisionDevice(String)} 的区别：要求 device 已存在，不会创建 user / device。</p>
     */
    @Transactional
    public CreatedApiKey resetKeyByDevice(String deviceId) {
        BridgeDevice existing = requireDevice(deviceId);
        revokeActiveKeysOfDevice(deviceId);
        return createKeyForDevice(existing.getUserId(), deviceId);
    }

    /**
     * 按 deviceId 仅撤销 active key，不发新 key（管理员封禁场景）。
     *
     * @return 实际撤销的 key 数量；0 表示该 device 当前无 active key
     */
    @Transactional
    public int revokeKeysByDevice(String deviceId) {
        requireDevice(deviceId);
        return revokeActiveKeysOfDevice(deviceId);
    }

    /**
     * 设备是否已有 active key（微信绑定流程：已有 key 则不再重复签发）。
     */
    public boolean hasActiveKey(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        Long count = apiKeyMapper.selectCount(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getDeviceId, deviceId)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        return count != null && count > 0;
    }

    /**
     * 查询设备当前 active key 的 prefix（不含明文）。
     */
    public Optional<String> findActiveKeyPrefix(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return Optional.empty();
        }
        BridgeApiKey key = apiKeyMapper.selectOne(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getDeviceId, deviceId)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active)
                        .last("LIMIT 1"));
        return key == null ? Optional.empty() : Optional.ofNullable(key.getKeyPrefix());
    }

    /**
     * 为已绑定设备签发新 key（不创建 user/device）。
     */
    @Transactional
    public CreatedApiKey issueKeyForBoundDevice(UUID userId, String deviceId) {
        revokeActiveKeysOfDevice(deviceId);
        return createKeyForDevice(userId, deviceId);
    }

    /**
     * 鉴权：按 apiKey 反查 userId（不绑定 device）。
     * 用于 ApiKeyAuthFilter 在不强制 device 路由的端点上（admin / conversations 等）做粗粒度认证。
     */
    public Optional<UUID> resolveUserId(String apiKey) {
        return findActiveKey(apiKey).map(BridgeApiKey::getUserId);
    }

    /**
     * 鉴权：联合校验 key + deviceId 都命中同一条 active 记录（Bridge hello 专用）。
     *
     * <p>命中失败统一返回 empty，不区分 INVALID_TOKEN / DEVICE_BOUND_TO_OTHER_USER，
     * 避免泄露"哪个错"的差异，提高 key 泄漏后偷换 device 的攻击难度。</p>
     */
    public Optional<UUID> resolveUserIdByDevice(String apiKey, String deviceId) {
        if (apiKey == null || apiKey.isBlank() || deviceId == null || deviceId.isBlank()) {
            return Optional.empty();
        }
        return findActiveKey(apiKey)
                .filter(k -> deviceId.equals(k.getDeviceId()))
                .map(BridgeApiKey::getUserId);
    }

    private UUID findOrCreateUserForDevice(String deviceId) {
        BridgeDevice existing = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, deviceId));
        if (existing != null) {
            existing.setLastSeenAt(LocalDateTime.now());
            deviceMapper.updateById(existing);
            return existing.getUserId();
        }
        AivoiceUser user = new AivoiceUser("device-" + deviceId);
        userMapper.insert(user);
        deviceMapper.insert(BridgeDevice.forProvisionedDevice(user.getId(), deviceId));
        return user.getId();
    }

    private BridgeDevice requireDevice(String deviceId) {
        BridgeDevice existing = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, deviceId));
        if (existing == null) {
            throw new IllegalArgumentException("DEVICE_NOT_FOUND: " + deviceId);
        }
        return existing;
    }

    private int revokeActiveKeysOfDevice(String deviceId) {
        List<BridgeApiKey> activeKeys = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getDeviceId, deviceId)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        LocalDateTime now = LocalDateTime.now();
        for (BridgeApiKey key : activeKeys) {
            key.setStatus(ApiKeyStatus.revoked);
            key.setRevokedAt(now);
            apiKeyMapper.updateById(key);
        }
        return activeKeys.size();
    }

    private Optional<BridgeApiKey> findActiveKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return Optional.empty();
        }
        String hash = ApiKeyHasher.hash(apiKey.trim());
        BridgeApiKey entity = apiKeyMapper.selectOne(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getKeyHash, hash)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        return Optional.ofNullable(entity);
    }

    private CreatedApiKey createKeyForDevice(UUID userId, String deviceId) {
        String plainKey = generatePlainKey();
        BridgeApiKey entity = new BridgeApiKey(
                userId,
                deviceId,
                ApiKeyHasher.hash(plainKey),
                ApiKeyHasher.prefix(plainKey));
        apiKeyMapper.insert(entity);
        return new CreatedApiKey(userId, plainKey, entity.getKeyPrefix(), entity.getCreatedAt());
    }

    private String generatePlainKey() {
        byte[] bytes = new byte[KEY_BYTES];
        secureRandom.nextBytes(bytes);
        return KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public record CreatedApiKey(UUID userId, String apiKey, String keyPrefix, LocalDateTime createdAt) {
    }
}
