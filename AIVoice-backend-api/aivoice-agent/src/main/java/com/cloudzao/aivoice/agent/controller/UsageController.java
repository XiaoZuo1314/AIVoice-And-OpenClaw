package com.cloudzao.aivoice.agent.controller;

import com.cloudzao.aivoice.agent.controller.dto.TodayUsageResponse;
import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.user.service.UsageAggregationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Token 用量查询 API（v2.0）。
 * <p>
 * 聚合维度为当前请求头 {@code X-Device-Id} 对应设备下的全部会话 turn。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@RestController
@RequestMapping("/api/v1/usage")
@RequiredArgsConstructor
@Tag(name = "Usage", description = "Token 用量聚合")
public class UsageController {

    private final UsageAggregationService usageAggregationService;

    /**
     * 查询当前设备今日 Token 用量汇总。
     * <p>
     * 鉴权与 chat 相同：依赖 {@link BridgeRoutingContext} 中的 deviceId。
     *
     * @return 六项用量 + 估算费用（USD）
     */
    @Operation(summary = "查询当前设备今日 Token 用量")
    @GetMapping("/today")
    public ResponseEntity<TodayUsageResponse> today() {
        String deviceId = BridgeRoutingContext.getBridgeId();
        TokenUsageDetail summary = usageAggregationService.summarizeToday(deviceId);
        return ResponseEntity.ok(new TodayUsageResponse(
                summary.inputTokens(),
                summary.outputTokens(),
                summary.cacheReadTokens(),
                summary.cacheWriteTokens(),
                summary.totalTokens(),
                summary.estimatedCostUsd()));
    }
}
