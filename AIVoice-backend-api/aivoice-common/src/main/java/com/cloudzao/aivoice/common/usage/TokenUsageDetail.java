package com.cloudzao.aivoice.common.usage;

import java.math.BigDecimal;

/**
 * 一次 LLM 调用的 Token 用量明细（v2.0）。
 * <p>
 * 与 OpenClaw {@code normalizeUsage}、{@code aivoice_chat_turn} 表字段及用量 API 六项对齐。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
public record TokenUsageDetail(
        Integer inputTokens,
        Integer outputTokens,
        Integer cacheReadTokens,
        Integer cacheWriteTokens,
        Integer totalTokens,
        BigDecimal estimatedCostUsd
) {
    /**
     * 全字段为 null 的空汇总，用于无设备 ID 或无历史 turn 的场景。
     *
     * @return 六项均为 null 的实例
     */
    public static TokenUsageDetail empty() {
        return new TokenUsageDetail(null, null, null, null, null, null);
    }
}
