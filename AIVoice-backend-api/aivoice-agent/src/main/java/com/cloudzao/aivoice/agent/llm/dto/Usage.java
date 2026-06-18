package com.cloudzao.aivoice.agent.llm.dto;

import com.cloudzao.aivoice.common.usage.RawUsage;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Agent 层归一化 Token 用量（不含费用字段）。
 * <p>
 * 由 {@link RawUsage} 解析上游 JSON；费用在落库前由 {@link com.cloudzao.aivoice.common.usage.UsageCostCalculator} 附加。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Usage(
        Integer inputTokens,
        Integer outputTokens,
        Integer cacheReadTokens,
        Integer cacheWriteTokens,
        Integer totalTokens
) {
    /**
     * 从上游原始 usage 构建五项明细。
     *
     * @param raw 反序列化结果；null 返回 null
     * @return 不含费用的 Usage
     */
    public static Usage fromRaw(RawUsage raw) {
        if (raw == null) {
            return null;
        }
        TokenUsageDetail detail = raw.toDetail();
        return new Usage(
                detail.inputTokens(),
                detail.outputTokens(),
                detail.cacheReadTokens(),
                detail.cacheWriteTokens(),
                detail.totalTokens());
    }

    /**
     * 转为通用 {@link TokenUsageDetail}（{@code estimatedCostUsd} 为 null）。
     *
     * @return 六项明细，费用字段待计算器填充
     */
    public TokenUsageDetail toDetail() {
        return new TokenUsageDetail(
                inputTokens, outputTokens, cacheReadTokens, cacheWriteTokens, totalTokens, null);
    }
}
