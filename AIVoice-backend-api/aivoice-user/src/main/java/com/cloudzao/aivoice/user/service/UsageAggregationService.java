package com.cloudzao.aivoice.user.service;

import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.user.mapper.AivoiceChatTurnMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 按设备维度聚合 Token 用量（v2.0）。
 * <p>
 * 数据来源：{@code aivoice_chat_turn} JOIN {@code aivoice_conversation}，仅统计 {@code status=done} 的 turn。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Service
@RequiredArgsConstructor
public class UsageAggregationService {

    private final AivoiceChatTurnMapper turnMapper;

    /**
     * 汇总指定设备「今日 00:00 至今」的 Token 用量与费用。
     *
     * @param deviceId 外部设备 ID，与 {@code X-Device-Id} 一致；空则返回全 null 的 empty 汇总
     * @return 六项用量明细；无数据时各字段为 null 或 0（由 SQL COALESCE 决定）
     */
    public TokenUsageDetail summarizeToday(String deviceId) {
        if (!StringUtils.hasText(deviceId)) {
            return TokenUsageDetail.empty();
        }
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        UsageSummaryRow row = turnMapper.summarizeByDeviceSince(deviceId, startOfDay);
        if (row == null) {
            return TokenUsageDetail.empty();
        }
        return new TokenUsageDetail(
                row.inputTokens(),
                row.outputTokens(),
                row.cacheReadTokens(),
                row.cacheWriteTokens(),
                row.totalTokens(),
                row.estimatedCostUsd());
    }

    /**
     * Mapper 聚合查询结果行（与 SQL 列别名对应）。
     *
     * @param inputTokens       输入 Token 合计
     * @param outputTokens      输出 Token 合计
     * @param cacheReadTokens   缓存读取 Token 合计
     * @param cacheWriteTokens  缓存写入 Token 合计
     * @param totalTokens       总 Token 合计
     * @param estimatedCostUsd  估算费用合计（USD）
     */
    public record UsageSummaryRow(
            Integer inputTokens,
            Integer outputTokens,
            Integer cacheReadTokens,
            Integer cacheWriteTokens,
            Integer totalTokens,
            BigDecimal estimatedCostUsd
    ) {
    }
}
