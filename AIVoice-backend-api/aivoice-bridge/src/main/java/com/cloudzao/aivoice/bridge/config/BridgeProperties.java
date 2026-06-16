package com.cloudzao.aivoice.bridge.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 本地 Bridge 配置。
 */
@ConfigurationProperties(prefix = "aivoice.bridge")
public record BridgeProperties(
        String relayUrl,
        String bridgeToken,
        String deviceId,
        String localGatewayUrl,
        String localGatewayToken,
        String chatPath,
        String modelsPath,
        Duration connectTimeout,
        Duration readTimeout,
        Duration reconnectMin,
        Duration reconnectMax,
        String platform,
        String bridgeVersion
) {
}
