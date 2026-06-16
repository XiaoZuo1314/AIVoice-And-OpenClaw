package com.cloudzao.aivoice.relay.protocol;

/**
 * task.chunk 载荷（Bridge → Relay）。
 */
public record TaskChunkPayload(
        String taskId,
        String delta
) {
}
