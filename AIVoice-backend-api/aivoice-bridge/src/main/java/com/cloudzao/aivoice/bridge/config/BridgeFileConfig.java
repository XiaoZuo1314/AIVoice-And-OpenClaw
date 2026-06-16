package com.cloudzao.aivoice.bridge.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BridgeFileConfig(
        String apiKey,
        String relayUrl,
        String deviceId,
        String bridgeId,
        String localGatewayUrl,
        String localGatewayToken
) {
}
