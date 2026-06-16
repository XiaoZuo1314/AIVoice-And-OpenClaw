package com.cloudzao.aivoice.relay.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Relay WebSocket Hub 配置。
 */
@ConfigurationProperties(prefix = "aivoice.relay")
public record RelayProperties(
        Boolean enabled,
        String websocketPath,
        String bridgeToken,
        String defaultBridgeId,
        Boolean legacyMode,
        Duration taskTimeout,
        Duration streamTimeout,
        Duration heartbeatInterval
) {
    public boolean isLegacyMode() {
        return legacyMode != null && legacyMode;
    }
}
