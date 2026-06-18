package com.cloudzao.aivoice.relay.protocol;

import java.util.List;

/**
 * {@code TASK_CHAT} 载荷（Relay → Bridge）。
 * <p>
 * v2.0：{@code history} 保留字段但云侧不再填充；多轮上下文由 {@code openclawSessionKey} 在 Gateway 维护。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
public record TaskChatPayload(
        String taskId,
        boolean stream,
        String message,
        String model,
        String systemPrompt,
        Double temperature,
        long deadlineMs,
        List<ChatHistoryEntry> history,
        /** OpenClaw session 键，映射到 Gateway 请求 {@code user} 字段 */
        String openclawSessionKey
) {
}
