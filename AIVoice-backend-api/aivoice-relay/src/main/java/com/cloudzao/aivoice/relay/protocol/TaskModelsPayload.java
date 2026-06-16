package com.cloudzao.aivoice.relay.protocol;

/**
 * task.models 载荷（Relay → Bridge）。
 */
public record TaskModelsPayload(
        String taskId,
        long deadlineMs
) {
}
