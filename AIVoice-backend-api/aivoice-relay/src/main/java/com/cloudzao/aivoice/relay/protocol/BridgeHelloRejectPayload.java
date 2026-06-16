package com.cloudzao.aivoice.relay.protocol;

/**
 * bridge.hello.reject 载荷。
 */
public record BridgeHelloRejectPayload(
        String reason
) {
}
