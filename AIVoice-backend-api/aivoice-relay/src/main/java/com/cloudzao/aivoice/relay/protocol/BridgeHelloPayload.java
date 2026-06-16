package com.cloudzao.aivoice.relay.protocol;

import java.util.List;

/**
 * bridge.hello 载荷。
 */
public record BridgeHelloPayload(
        String bridgeId,
        String token,
        String platform,
        String bridgeVersion,
        String localGatewayUrl,
        List<String> capabilities
) {
}
