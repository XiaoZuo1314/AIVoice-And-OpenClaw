package com.cloudzao.aivoice.relay.protocol;

/**
 * task.error 载荷（Bridge → Relay）。
 */
public record TaskErrorPayload(
        String taskId,
        String code,
        String message,
        Integer upstreamStatus,
        String upstreamBody
) {
}
