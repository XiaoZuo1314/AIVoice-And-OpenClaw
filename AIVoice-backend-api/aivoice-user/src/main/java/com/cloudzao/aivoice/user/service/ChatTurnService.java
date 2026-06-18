package com.cloudzao.aivoice.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.user.domain.MessageStatus;
import com.cloudzao.aivoice.user.entity.AivoiceChatTurn;
import com.cloudzao.aivoice.user.mapper.AivoiceChatTurnMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * 对话轮次（chat turn）持久化服务（v2.0）。
 * <p>
 * 一次 {@code POST /chat} 对应 {@link AivoiceChatTurn} 一行，仅存储 Token 用量与状态元数据，不存正文。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Service
@RequiredArgsConstructor
public class ChatTurnService {

    private final AivoiceChatTurnMapper turnMapper;

    /**
     * 按会话 + 客户端幂等键查询 turn。
     *
     * @param conversationId 会话 ID
     * @param clientMsgId    前端幂等键；空则返回 empty
     * @return 已存在的 turn，无则 empty
     */
    public Optional<AivoiceChatTurn> findByClientMsgId(UUID conversationId, String clientMsgId) {
        if (conversationId == null || !StringUtils.hasText(clientMsgId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(turnMapper.selectOne(
                new LambdaQueryWrapper<AivoiceChatTurn>()
                        .eq(AivoiceChatTurn::getConversationId, conversationId)
                        .eq(AivoiceChatTurn::getClientMsgId, clientMsgId)));
    }

    /**
     * 创建 generating 占位 turn；若 clientMsgId 已存在则直接返回已有行。
     *
     * @param conversationId 会话 ID
     * @param model          预期模型
     * @param clientMsgId    可选幂等键
     * @return 新建或已存在的 turn
     */
    @Transactional
    public AivoiceChatTurn createPlaceholder(UUID conversationId, String model, String clientMsgId) {
        if (StringUtils.hasText(clientMsgId)) {
            Optional<AivoiceChatTurn> existing = findByClientMsgId(conversationId, clientMsgId);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        AivoiceChatTurn turn = AivoiceChatTurn.placeholder(conversationId, model, clientMsgId);
        turnMapper.insert(turn);
        return turn;
    }

    /**
     * 标记 turn 完成并写入六项 Token 用量与估算费用。
     *
     * @param turnId turn 主键
     * @param model    实际响应模型（可覆盖占位时的 model）
     * @param usage    归一化用量；可为 null
     */
    @Transactional
    public void finishTurn(UUID turnId, String model, TokenUsageDetail usage) {
        AivoiceChatTurn turn = requireTurn(turnId);
        if (StringUtils.hasText(model)) {
            turn.setModel(model);
        }
        if (usage != null) {
            turn.setInputTokens(usage.inputTokens());
            turn.setOutputTokens(usage.outputTokens());
            turn.setCacheReadTokens(usage.cacheReadTokens());
            turn.setCacheWriteTokens(usage.cacheWriteTokens());
            turn.setTotalTokens(usage.totalTokens());
            turn.setEstimatedCostUsd(usage.estimatedCostUsd());
        }
        turn.setStatus(MessageStatus.done);
        turn.setFinishedAt(LocalDateTime.now());
        turnMapper.updateById(turn);
    }

    /**
     * 流式或客户端断开导致的中止。
     *
     * @param turnId turn 主键
     * @param reason 中止原因描述
     */
    @Transactional
    public void markAborted(UUID turnId, String reason) {
        AivoiceChatTurn turn = requireTurn(turnId);
        turn.setStatus(MessageStatus.aborted);
        turn.setErrorMessage(reason);
        turn.setFinishedAt(LocalDateTime.now());
        turnMapper.updateById(turn);
    }

    /**
     * 上游或业务异常。
     *
     * @param turnId       turn 主键
     * @param code         错误码，如 {@code GATEWAY_UPSTREAM}
     * @param errorMessage 错误描述
     */
    @Transactional
    public void markError(UUID turnId, String code, String errorMessage) {
        AivoiceChatTurn turn = requireTurn(turnId);
        turn.setStatus(MessageStatus.error);
        turn.setErrorCode(code);
        turn.setErrorMessage(errorMessage);
        turn.setFinishedAt(LocalDateTime.now());
        turnMapper.updateById(turn);
    }

    /**
     * 按主键加载 turn，不存在则抛错。
     *
     * @param turnId turn 主键
     * @return 实体
     * @throws IllegalArgumentException {@code TURN_NOT_FOUND}
     */
    private AivoiceChatTurn requireTurn(UUID turnId) {
        AivoiceChatTurn turn = turnMapper.selectById(turnId);
        if (turn == null) {
            throw new IllegalArgumentException("TURN_NOT_FOUND");
        }
        return turn;
    }
}
