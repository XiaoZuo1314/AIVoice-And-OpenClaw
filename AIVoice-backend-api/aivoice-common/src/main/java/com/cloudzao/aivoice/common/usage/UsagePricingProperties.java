package com.cloudzao.aivoice.common.usage;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 模型 Token 单价配置（USD / 百万 Token），用于估算 {@code estimatedCostUsd}。
 * <p>
 * 配置前缀：{@code aivoice.usage.pricing}。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@ConfigurationProperties(prefix = "aivoice.usage.pricing")
public record UsagePricingProperties(
        /** 按模型名覆盖的价目表 */
        Map<String, ModelPricing> models,
        /** 未命中 models 时使用的默认价目 */
        ModelPricing defaultPricing
) {
    public UsagePricingProperties {
        if (models == null) {
            models = Map.of();
        }
        if (defaultPricing == null) {
            defaultPricing = new ModelPricing(
                    new BigDecimal("0.15"),
                    new BigDecimal("0.60"),
                    new BigDecimal("0.075"),
                    new BigDecimal("0.30"));
        }
    }

    /**
     * 单模型四项单价（每百万 Token，USD）。
     *
     * @param inputPerMillion      输入 Token
     * @param outputPerMillion     输出 Token
     * @param cacheReadPerMillion  缓存读取 Token
     * @param cacheWritePerMillion 缓存写入 Token
     */
    public record ModelPricing(
            BigDecimal inputPerMillion,
            BigDecimal outputPerMillion,
            BigDecimal cacheReadPerMillion,
            BigDecimal cacheWritePerMillion
    ) {
    }
}
