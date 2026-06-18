package com.cloudzao.aivoice.relay.protocol;

/**
 * Token 用量（Relay 协议层，v2.0 五项明细，不含费用）。
 * <p>
 * 费用在 Agent 侧由 {@link com.cloudzao.aivoice.common.usage.UsageCostCalculator} 计算后写入 PG。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
public record TokenUsagePayload(
        Integer inputTokens,
        Integer outputTokens,
        Integer cacheReadTokens,
        Integer cacheWriteTokens,
        Integer totalTokens
) {
    /**
     * 从内部用量 DTO 转为 Relay 协议载荷（丢弃 {@code estimatedCostUsd}）。
     *
     * @param detail 归一化用量；null 返回 null
     * @return 协议层五项用量
     */
    public static TokenUsagePayload fromDetail(com.cloudzao.aivoice.common.usage.TokenUsageDetail detail) {
        if (detail == null) {
            return null;
        }
        return new TokenUsagePayload(
                detail.inputTokens(),
                detail.outputTokens(),
                detail.cacheReadTokens(),
                detail.cacheWriteTokens(),
                detail.totalTokens());
    }
}
