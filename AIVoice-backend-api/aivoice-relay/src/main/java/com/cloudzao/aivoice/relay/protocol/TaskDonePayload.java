package com.cloudzao.aivoice.relay.protocol;

/**
 * task.done 载荷（Bridge → Relay，流式结束）。
 */
public record TaskDonePayload(
        String taskId,
        String model,
        TokenUsagePayload usage
) {
}
