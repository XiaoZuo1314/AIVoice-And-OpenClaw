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

@Service
@RequiredArgsConstructor
public class ApiKeyService {

    private static final String KEY_PREFIX = "ock_";
    private static final int KEY_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();
    private final AivoiceUserMapper userMapper;
    private final BridgeApiKeyMapper apiKeyMapper;
    private final BridgeDeviceMapper deviceMapper;

    @Transactional
    public CreatedApiKey createUserWithKey(String displayName) {
        AivoiceUser user = new AivoiceUser(displayName);
        userMapper.insert(user);
        return createKeyForUser(user.getId());
    }

    @Transactional
    public CreatedApiKey resetKey(UUID userId) {
        revokeActiveKeys(userId);
        return createKeyForUser(userId);
    }

    /**
     * 按外部 deviceId 配发 API Key（幂等，每次轮换 key）。
     *
     * <p>同一 deviceId 多次调用：复用 user/bridge_device 行，撤销旧 active key，签发新 key。
     * deviceId 是 Python 端外部标识（SN/出厂编号等），与 bridge 自算的 bridgeId 是两套独立体系，
     * 本接口不做关联。</p>
     */
    @Transactional
    public CreatedApiKey provisionDevice(String deviceId) {
        BridgeDevice existing = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>()
                        .eq(BridgeDevice::getDeviceId, deviceId));
        UUID userId;
        if (existing == null) {
            AivoiceUser user = new AivoiceUser("device-" + deviceId);
            userMapper.insert(user);
            userId = user.getId();
            deviceMapper.insert(BridgeDevice.forProvisionedDevice(userId, deviceId));
        } else {
            userId = existing.getUserId();
            existing.setLastSeenAt(LocalDateTime.now());
            deviceMapper.updateById(existing);
        }
        revokeActiveKeys(userId);
        return createKeyForUser(userId);
    }

    private void revokeActiveKeys(UUID userId) {
        List<BridgeApiKey> activeKeys = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getUserId, userId)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        LocalDateTime now = LocalDateTime.now();
        for (BridgeApiKey key : activeKeys) {
            key.setStatus(ApiKeyStatus.revoked);
            key.setRevokedAt(now);
            apiKeyMapper.updateById(key);
        }
    }

    public Optional<UUID> resolveUserId(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return Optional.empty();
        }
        String hash = ApiKeyHasher.hash(apiKey.trim());
        BridgeApiKey entity = apiKeyMapper.selectOne(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getKeyHash, hash)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        return entity == null ? Optional.empty() : Optional.of(entity.getUserId());
    }

    private CreatedApiKey createKeyForUser(UUID userId) {
        String plainKey = generatePlainKey();
        BridgeApiKey entity = new BridgeApiKey(
                userId,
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
