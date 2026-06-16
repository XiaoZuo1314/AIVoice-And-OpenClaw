package com.cloudzao.aivoice.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "aivoice.user")
public record UserAuthProperties(
        Boolean chatAuthEnabled,
        String legacyDefaultBridgeId,
        Boolean relayLegacyMode,
        String legacyBridgeToken
) {
    public boolean isChatAuthEnabled() {
        return chatAuthEnabled != null && chatAuthEnabled;
    }

    public boolean isRelayLegacyMode() {
        return relayLegacyMode == null || relayLegacyMode;
    }
}
