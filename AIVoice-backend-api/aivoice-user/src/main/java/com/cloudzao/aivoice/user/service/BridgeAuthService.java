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

  public HelloAuthResult authenticateHello(String token, String deviceId) {
    if (!StringUtils.hasText(token) || !StringUtils.hasText(deviceId)) {
      return HelloAuthResult.fail(HelloAuthStatus.INVALID_TOKEN);
    }

    if (authProperties.isRelayLegacyMode()
        && StringUtils.hasText(authProperties.legacyBridgeToken())
        && token.equals(authProperties.legacyBridgeToken())) {
      return HelloAuthResult.ok(LEGACY_USER_ID, deviceId.trim());
    }

    Optional<UUID> userId = apiKeyService.resolveUserId(token);
    if (userId.isEmpty()) {
      return HelloAuthResult.fail(HelloAuthStatus.INVALID_TOKEN);
    }

    try {
      bridgeDeviceService.bindOnHello(userId.get(), deviceId);
    } catch (BridgeDeviceService.DeviceBindingException e) {
      return mapBindingFailure(e.getMessage());
    }

    return HelloAuthResult.ok(userId.get(), deviceId.trim());
  }

  private HelloAuthResult mapBindingFailure(String code) {
    if ("DEVICE_NOT_FOUND".equals(code)) {
      return HelloAuthResult.fail(HelloAuthStatus.INVALID_DEVICE_ID);
    }
    if ("DEVICE_BOUND_TO_OTHER_USER".equals(code)) {
      return HelloAuthResult.fail(HelloAuthStatus.DEVICE_BOUND_TO_OTHER_USER);
    }
    return HelloAuthResult.fail(HelloAuthStatus.INVALID_DEVICE_ID);
  }

  public Optional<UUID> authenticateApiKey(String apiKey) {
    return apiKeyService.resolveUserId(apiKey);
  }
}
