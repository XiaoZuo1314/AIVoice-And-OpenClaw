package com.cloudzao.aivoice.relay.protocol;

/**
 * task.result 载荷（Bridge → Relay）。
 */
public record TaskResultPayload(
        String taskId,
        String model,
        String reply,
        TokenUsagePayload usage
) {
}
