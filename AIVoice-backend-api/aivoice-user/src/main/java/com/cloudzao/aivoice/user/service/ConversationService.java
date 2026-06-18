package com.cloudzao.aivoice.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.domain.ConversationStatus;
import com.cloudzao.aivoice.user.entity.AivoiceConversation;
import com.cloudzao.aivoice.user.mapper.AivoiceConversationMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 会话元数据 CRUD 服务。
 * <p>
 * v2.0：创建时生成 {@code openclawSessionKey}（{@code aivoice:conv:{id}}），供 OpenClaw 本机维护多轮上下文。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Service
@RequiredArgsConstructor
public class ConversationService {

    private final AivoiceConversationMapper conversationMapper;

    @Transactional
    public AivoiceConversation create(
            UUID userId, String deviceId, String title, String model, String systemPrompt) {
        AivoiceConversation conversation = AivoiceConversation.create(
                userId, deviceId, title, model, systemPrompt);
        conversationMapper.insert(conversation);
        return conversation;
    }

    public Optional<AivoiceConversation> findActive(UUID userId, UUID conversationId) {
        if (userId == null || conversationId == null) {
            return Optional.empty();
        }
        AivoiceConversation found = conversationMapper.selectOne(
                new LambdaQueryWrapper<AivoiceConversation>()
                        .eq(AivoiceConversation::getId, conversationId)
                        .eq(AivoiceConversation::getUserId, userId)
                        .eq(AivoiceConversation::getStatus, ConversationStatus.active));
        return Optional.ofNullable(found);
    }

    /**
     * 按用户与设备分页列出未删除会话。
     * <p>
     * {@code deviceId} 为空时不按设备过滤（兼容旧调用）；v2.0 API 应始终传入当前设备 ID。
     *
     * @param userId   用户 ID
     * @param deviceId 外部设备 ID，可为 null
     * @param page     页码，最小 1
     * @param size     每页条数，限制在 1~100
     * @return 分页结果
     */
    public ConversationPage listByUserAndDevice(UUID userId, String deviceId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        int offset = (safePage - 1) * safeSize;
        LambdaQueryWrapper<AivoiceConversation> wrapper = new LambdaQueryWrapper<AivoiceConversation>()
                .eq(AivoiceConversation::getUserId, userId)
                .eq(StringUtils.hasText(deviceId), AivoiceConversation::getDeviceId, deviceId)
                .ne(AivoiceConversation::getStatus, ConversationStatus.deleted)
                .orderByDesc(AivoiceConversation::getLastMessageAt)
                .orderByDesc(AivoiceConversation::getCreatedAt);
        long total = conversationMapper.selectCount(wrapper);
        List<AivoiceConversation> records = conversationMapper.selectList(
                wrapper.last("LIMIT " + safeSize + " OFFSET " + offset));
        return new ConversationPage(records, safePage, safeSize, total);
    }

    /** @deprecated 使用 {@link #listByUserAndDevice(UUID, String, int, int)} */
    @Deprecated
    public ConversationPage listByUser(UUID userId, int page, int size) {
        return listByUserAndDevice(userId, null, page, size);
    }

    public record ConversationPage(
            List<AivoiceConversation> records,
            int page,
            int size,
            long total
    ) {
    }

    @Transactional
    public AivoiceConversation update(
            UUID userId,
            UUID conversationId,
            String title,
            String model,
            String systemPrompt,
            ConversationStatus status,
            Integer expectedVersion) {
        AivoiceConversation conversation = requireOwnedActive(userId, conversationId);
        if (expectedVersion != null && !expectedVersion.equals(conversation.getVersion())) {
            throw new IllegalArgumentException("CONVERSATION_VERSION_CONFLICT");
        }
        if (StringUtils.hasText(title)) {
            conversation.setTitle(title);
        }
        if (model != null) {
            conversation.setModel(model);
        }
        if (systemPrompt != null) {
            conversation.setSystemPrompt(systemPrompt);
        }
        if (status != null) {
            conversation.setStatus(status);
        }
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.updateById(conversation);
        return conversation;
    }

    @Transactional
    public void softDelete(UUID userId, UUID conversationId) {
        AivoiceConversation conversation = requireOwned(userId, conversationId);
        conversation.setStatus(ConversationStatus.deleted);
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.updateById(conversation);
    }

    @Transactional
    public void touchLastMessageAt(UUID conversationId, LocalDateTime ts) {
        if (conversationId == null) {
            return;
        }
        AivoiceConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null) {
            return;
        }
        conversation.setLastMessageAt(ts != null ? ts : LocalDateTime.now());
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.updateById(conversation);
    }

    private AivoiceConversation requireOwned(UUID userId, UUID conversationId) {
        AivoiceConversation conversation = conversationMapper.selectOne(
                new LambdaQueryWrapper<AivoiceConversation>()
                        .eq(AivoiceConversation::getId, conversationId)
                        .eq(AivoiceConversation::getUserId, userId)
                        .ne(AivoiceConversation::getStatus, ConversationStatus.deleted));
        if (conversation == null) {
            throw new IllegalArgumentException("CONVERSATION_NOT_FOUND");
        }
        return conversation;
    }

    private AivoiceConversation requireOwnedActive(UUID userId, UUID conversationId) {
        return findActive(userId, conversationId)
                .orElseThrow(() -> new IllegalArgumentException("CONVERSATION_NOT_FOUND"));
    }
}
