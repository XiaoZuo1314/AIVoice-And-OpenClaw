package com.cloudzao.aivoice.common.usage;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * OpenAI / Anthropic 兼容的 usage JSON 反序列化，并归一化为 {@link TokenUsageDetail}。
 * <p>
 * 兼容 {@code prompt_tokens}、{@code input_tokens}、{@code cache_read_input_tokens} 等多种上游字段命名。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RawUsage(
        @JsonProperty("prompt_tokens") Integer promptTokens,
        @JsonProperty("completion_tokens") Integer completionTokens,
        @JsonProperty("total_tokens") Integer totalTokens,
        @JsonProperty("input_tokens") Integer inputTokens,
        @JsonProperty("output_tokens") Integer outputTokens,
        @JsonProperty("cache_read_input_tokens") Integer cacheReadInputTokens,
        @JsonProperty("cache_creation_input_tokens") Integer cacheCreationInputTokens,
        @JsonProperty("prompt_tokens_details") PromptTokensDetails promptTokensDetails
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PromptTokensDetails(
            @JsonProperty("cached_tokens") Integer cachedTokens
    ) {
    }

    /**
     * 将上游原始 usage 映射为内部六项明细（不含费用，由 {@link UsageCostCalculator} 另行计算）。
     *
     * @return 归一化用量；各字段可能为 null
     */
    public TokenUsageDetail toDetail() {
        Integer cacheRead = cacheReadInputTokens;
        if (cacheRead == null && promptTokensDetails != null) {
            cacheRead = promptTokensDetails.cachedTokens();
        }
        Integer cacheWrite = cacheCreationInputTokens;

        // OpenAI 风格：prompt_tokens 含缓存命中，需减去 cached 得到净输入
        Integer input = inputTokens;
        if (input == null && promptTokens != null) {
            int cached = cacheRead != null ? cacheRead : 0;
            input = Math.max(0, promptTokens - cached);
        }

        Integer output = outputTokens != null ? outputTokens : completionTokens;
        return new TokenUsageDetail(input, output, cacheRead, cacheWrite, totalTokens, null);
    }
}
