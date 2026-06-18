package com.cloudzao.aivoice.common.usage;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 根据 Token 明细与模型价目表估算费用（USD）。
 * <p>
 * 价目来源：{@link UsagePricingProperties}（{@code aivoice.usage.pricing.*}）。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Component
public class UsageCostCalculator {

    private static final BigDecimal ONE_MILLION = new BigDecimal("1000000");

    private final UsagePricingProperties pricingProperties;

    public UsageCostCalculator(UsagePricingProperties pricingProperties) {
        this.pricingProperties = pricingProperties;
    }

    /**
     * 估算单次调用的美元费用。
     *
     * @param model 模型标识；未配置专属价目时使用 defaultPricing
     * @param usage Token 明细；null 返回 null
     * @return 费用（保留 6 位小数）；无 token 或无价目时返回 null
     */
    public BigDecimal estimateCost(String model, TokenUsageDetail usage) {
        if (usage == null) {
            return null;
        }
        UsagePricingProperties.ModelPricing rates = resolveRates(model);
        if (rates == null) {
            return null;
        }
        BigDecimal cost = BigDecimal.ZERO;
        boolean hasAny = false;
        if (usage.inputTokens() != null && usage.inputTokens() > 0) {
            cost = cost.add(rateCost(usage.inputTokens(), rates.inputPerMillion()));
            hasAny = true;
        }
        if (usage.outputTokens() != null && usage.outputTokens() > 0) {
            cost = cost.add(rateCost(usage.outputTokens(), rates.outputPerMillion()));
            hasAny = true;
        }
        if (usage.cacheReadTokens() != null && usage.cacheReadTokens() > 0) {
            cost = cost.add(rateCost(usage.cacheReadTokens(), rates.cacheReadPerMillion()));
            hasAny = true;
        }
        if (usage.cacheWriteTokens() != null && usage.cacheWriteTokens() > 0) {
            cost = cost.add(rateCost(usage.cacheWriteTokens(), rates.cacheWritePerMillion()));
            hasAny = true;
        }
        return hasAny ? cost.setScale(6, RoundingMode.HALF_UP) : null;
    }

    /**
     * 在原有用量明细上附加 {@code estimatedCostUsd} 字段。
     *
     * @param model 模型标识
     * @param usage 原始用量；null 返回 null
     * @return 带费用的新 {@link TokenUsageDetail}
     */
    public TokenUsageDetail withCost(String model, TokenUsageDetail usage) {
        if (usage == null) {
            return null;
        }
        BigDecimal cost = estimateCost(model, usage);
        return new TokenUsageDetail(
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheReadTokens(),
                usage.cacheWriteTokens(),
                usage.totalTokens(),
                cost);
    }

    private UsagePricingProperties.ModelPricing resolveRates(String model) {
        if (StringUtils.hasText(model) && pricingProperties.models().containsKey(model)) {
            return pricingProperties.models().get(model);
        }
        return pricingProperties.defaultPricing();
    }

    private static BigDecimal rateCost(int tokens, BigDecimal perMillion) {
        if (perMillion == null) {
            return BigDecimal.ZERO;
        }
        return perMillion
                .multiply(BigDecimal.valueOf(tokens))
                .divide(ONE_MILLION, 10, RoundingMode.HALF_UP);
    }
}
