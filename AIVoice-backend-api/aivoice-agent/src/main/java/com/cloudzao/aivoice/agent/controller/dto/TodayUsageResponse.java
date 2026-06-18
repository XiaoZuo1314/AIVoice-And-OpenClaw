package com.cloudzao.aivoice.agent.controller.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * {@code GET /api/v1/usage/today} 响应体。
 * <p>
 * 按请求头 {@code X-Device-Id} 对应设备，汇总当日已完成 turn 的六项 Token 用量与估算费用。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Schema(name = "TodayUsageResponse", description = "当前设备今日 Token 用量汇总")
public record TodayUsageResponse(
        @Schema(description = "输入 Token 数")
        Integer inputTokens,

        @Schema(description = "输出 Token 数")
        Integer outputTokens,

        @Schema(description = "缓存读取 Token 数")
        Integer cacheReadTokens,

        @Schema(description = "缓存写入 Token 数")
        Integer cacheWriteTokens,

        @Schema(description = "Token 总数")
        Integer totalTokens,

        @Schema(description = "估算费用（USD）")
        BigDecimal estimatedCostUsd
) {
}
