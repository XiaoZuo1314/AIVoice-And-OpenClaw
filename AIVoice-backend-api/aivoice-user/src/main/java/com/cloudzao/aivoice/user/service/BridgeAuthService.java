package com.cloudzao.aivoice.user.service;

import com.cloudzao.aivoice.user.config.UserAuthProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BridgeAuthService {

  /** 内测 legacy 模式使用的固定 userId。 */
  public static final UUID LEGACY_USER_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000001");

  private final ApiKeyService apiKeyService;
  private final BridgeDeviceService bridgeDeviceService;
  private final UserAuthProperties authProperties;

  /**
   * Bridge hello 鉴权。v1.8 起改为 <b>token + deviceId 联合校</b>（方案 C）：
   * 一次查询同时验证 key 有效且签发给该 device，命中失败统一返回 INVALID_TOKEN，
   * 不再细分 DEVICE_BOUND_TO_OTHER_USER（提高 key 泄漏后偷换 device 的攻击难度）。
   */
  public HelloAuthResult authenticateHello(String token, String deviceId) {
    if (!StringUtils.hasText(token) || !StringUtils.hasText(deviceId)) {
      return HelloAuthResult.fail(HelloAuthStatus.INVALID_TOKEN);
    }

    if (authProperties.isRelayLegacyMode()
        && StringUtils.hasText(authProperties.legacyBridgeToken())
        && token.equals(authProperties.legacyBridgeToken())) {
      return HelloAuthResult.ok(LEGACY_USER_ID, deviceId.trim());
    }

    Optional<UUID> userId = apiKeyService.resolveUserIdByDevice(token, deviceId);
    if (userId.isEmpty()) {
      return HelloAuthResult.fail(HelloAuthStatus.INVALID_TOKEN);
    }

    bridgeDeviceService.touchLastSeen(deviceId);
    return HelloAuthResult.ok(userId.get(), deviceId.trim());
  }

  public Optional<UUID> authenticateApiKey(String apiKey) {
    return apiKeyService.resolveUserId(apiKey);
  }
}
