package com.cloudzao.aivoice.relay.protocol;

/**
 * task.models.result 载荷（Bridge → Relay）。
 */
public record TaskModelsResultPayload(
        String taskId,
        String body
) {
}
