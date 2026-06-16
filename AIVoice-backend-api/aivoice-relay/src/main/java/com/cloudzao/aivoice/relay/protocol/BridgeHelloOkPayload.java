package com.cloudzao.aivoice.relay.protocol;

/**
 * bridge.hello.ok 载荷。
 */
public record BridgeHelloOkPayload(
        String sessionId,
        long serverTime,
        int heartbeatIntervalSec,
        int maxTaskTimeoutSec
) {
}
