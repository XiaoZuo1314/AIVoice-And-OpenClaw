package com.cloudzao.aivoice.relay.protocol;

/**
 * task.chat 载荷（Relay → Bridge）。
 */
public record TaskChatPayload(
        String taskId,
        boolean stream,
        String message,
        String model,
        String systemPrompt,
        Double temperature,
        long deadlineMs
) {
}
