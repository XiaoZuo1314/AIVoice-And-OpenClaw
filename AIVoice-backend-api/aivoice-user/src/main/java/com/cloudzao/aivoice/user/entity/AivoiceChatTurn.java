package com.cloudzao.aivoice.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cloudzao.aivoice.user.domain.MessageStatus;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 对话轮次用量实体（v2.0）。
 * <p>
 * 一次 {@code POST /chat} 对应表 {@code aivoice_chat_turn} 一行，仅持久化 Token 用量与状态元数据，不存聊天正文。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@TableName("aivoice_chat_turn")
@Getter
@Setter
@NoArgsConstructor
public class AivoiceChatTurn {

    @TableId(type = IdType.INPUT)
    private UUID id;

    /** 所属会话 ID */
    private UUID conversationId;

    /** 客户端幂等键；同会话内重试复用同一值 */
    private String clientMsgId;

    /** 实际或预期的模型标识 */
    private String model;

    private Integer inputTokens;

    private Integer outputTokens;

    private Integer cacheReadTokens;

    private Integer cacheWriteTokens;

    private Integer totalTokens;

    private BigDecimal estimatedCostUsd;

    /** 轮次状态：generating / done / aborted / error */
    private MessageStatus status;

    /** 错误码，如 {@code GATEWAY_UPSTREAM} */
    private String errorCode;

    /** 错误或中止原因描述 */
    private String errorMessage;

    private LocalDateTime createdAt;

    /** 完成、中止或出错时间 */
    private LocalDateTime finishedAt;

    /**
     * 创建 {@code generating} 占位 turn，待上游返回后由 {@link com.cloudzao.aivoice.user.service.ChatTurnService} 落终态。
     *
     * @param conversationId 会话 ID
     * @param model          预期模型
     * @param clientMsgId    可选幂等键
     * @return 未持久化的新实体实例
     */
    public static AivoiceChatTurn placeholder(UUID conversationId, String model, String clientMsgId) {
        AivoiceChatTurn turn = new AivoiceChatTurn();
        turn.id = UUID.randomUUID();
        turn.conversationId = conversationId;
        turn.model = model;
        turn.clientMsgId = clientMsgId;
        turn.status = MessageStatus.generating;
        turn.createdAt = LocalDateTime.now();
        return turn;
    }
}
