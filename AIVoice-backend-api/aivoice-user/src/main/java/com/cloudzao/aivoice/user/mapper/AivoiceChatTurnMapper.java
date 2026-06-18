package com.cloudzao.aivoice.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cloudzao.aivoice.user.entity.AivoiceChatTurn;
import com.cloudzao.aivoice.user.service.UsageAggregationService.UsageSummaryRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * {@code aivoice_chat_turn} 表 MyBatis Mapper。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
public interface AivoiceChatTurnMapper extends BaseMapper<AivoiceChatTurn> {

    /**
     * 按设备 ID 汇总指定时间点以来已完成 turn 的 Token 用量。
     *
     * @param deviceId 外部设备 ID
     * @param since    统计起始时间（含），通常为当日 00:00
     * @return 聚合行；无匹配数据时各列为 0
     */
    @Select("""
            SELECT
                COALESCE(SUM(t.input_tokens), 0)        AS inputTokens,
                COALESCE(SUM(t.output_tokens), 0)       AS outputTokens,
                COALESCE(SUM(t.cache_read_tokens), 0)   AS cacheReadTokens,
                COALESCE(SUM(t.cache_write_tokens), 0)  AS cacheWriteTokens,
                COALESCE(SUM(t.total_tokens), 0)        AS totalTokens,
                COALESCE(SUM(t.estimated_cost_usd), 0)  AS estimatedCostUsd
            FROM aivoice_chat_turn t
            INNER JOIN aivoice_conversation c ON c.id = t.conversation_id
            WHERE c.device_id = #{deviceId}
              AND t.created_at >= #{since}
              AND t.status = 'done'
            """)
    UsageSummaryRow summarizeByDeviceSince(@Param("deviceId") String deviceId, @Param("since") LocalDateTime since);
}
