package com.cloudzao.aivoice.relay.protocol;

/**
 * Token 用量（Relay 协议层）。
 */
public record TokenUsagePayload(
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens
) {
}
