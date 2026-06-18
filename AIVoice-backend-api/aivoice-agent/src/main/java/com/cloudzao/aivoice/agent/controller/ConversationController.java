package com.cloudzao.aivoice.agent.controller;

import com.cloudzao.aivoice.agent.controller.dto.ConversationPageResponse;
import com.cloudzao.aivoice.agent.controller.dto.ConversationResponse;
import com.cloudzao.aivoice.agent.controller.dto.CreateConversationRequest;
import com.cloudzao.aivoice.agent.controller.dto.UpdateConversationRequest;
import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.user.domain.ConversationStatus;
import com.cloudzao.aivoice.user.entity.AivoiceConversation;
import com.cloudzao.aivoice.user.service.ConversationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * 多轮对话会话 REST API（v2.0）。
 * <p>
 * 云侧仅管理会话元数据；聊天正文由 App 本地存储，历史消息接口已移除。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@RestController
@RequestMapping("/api/v1/conversations")
@RequiredArgsConstructor
@Tag(name = "Conversations", description = "多轮对话会话管理")
public class ConversationController {

    private final ConversationService conversationService;

    @Operation(summary = "创建会话")
    @PostMapping
    public ResponseEntity<ConversationResponse> create(@RequestBody(required = false) CreateConversationRequest request) {
        UUID userId = requireUserId();
        String deviceId = BridgeRoutingContext.getBridgeId();
        AivoiceConversation created = conversationService.create(
                userId,
                deviceId,
                request != null ? request.title() : null,
                request != null ? request.model() : null,
                request != null ? request.systemPrompt() : null);
        return ResponseEntity.ok(toResponse(created));
    }

    @Operation(summary = "分页列出当前设备下的会话")
    @GetMapping
    public ResponseEntity<ConversationPageResponse> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        UUID userId = requireUserId();
        String deviceId = BridgeRoutingContext.getBridgeId();
        ConversationService.ConversationPage result =
                conversationService.listByUserAndDevice(userId, deviceId, page, size);
        return ResponseEntity.ok(new ConversationPageResponse(
                result.records().stream().map(this::toResponse).toList(),
                result.page(),
                result.size(),
                result.total()));
    }

    @Operation(summary = "会话详情")
    @GetMapping("/{id}")
    public ResponseEntity<ConversationResponse> detail(@PathVariable UUID id) {
        UUID userId = requireUserId();
        AivoiceConversation conversation = conversationService.findActive(userId, id)
                .orElseThrow(() -> new IllegalArgumentException("CONVERSATION_NOT_FOUND"));
        return ResponseEntity.ok(toResponse(conversation));
    }

    @Operation(summary = "更新会话（改名 / 模型 / 归档）")
    @PatchMapping("/{id}")
    public ResponseEntity<ConversationResponse> update(
            @PathVariable UUID id,
            @RequestBody UpdateConversationRequest request) {
        UUID userId = requireUserId();
        ConversationStatus status = request != null ? request.status() : null;
        AivoiceConversation updated = conversationService.update(
                userId,
                id,
                request != null ? request.title() : null,
                request != null ? request.model() : null,
                request != null ? request.systemPrompt() : null,
                status,
                request != null ? request.expectedVersion() : null);
        return ResponseEntity.ok(toResponse(updated));
    }

    @Operation(summary = "软删除会话")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        conversationService.softDelete(requireUserId(), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * 从鉴权上下文取当前用户 ID。
     *
     * @return 用户 UUID
     * @throws IllegalArgumentException 未绑定用户时 {@code USER_ID_REQUIRED}
     */
    private UUID requireUserId() {
        UUID userId = BridgeRoutingContext.getUserId();
        if (userId == null) {
            throw new IllegalArgumentException("USER_ID_REQUIRED");
        }
        return userId;
    }

    /**
     * 实体转 API 响应 DTO。
     *
     * @param conversation 持久化实体
     * @return 含 {@code openclawSessionKey} 的响应
     */
    private ConversationResponse toResponse(AivoiceConversation conversation) {
        return new ConversationResponse(
                conversation.getId(),
                conversation.getDeviceId(),
                conversation.getTitle(),
                conversation.getModel(),
                conversation.getSystemPrompt(),
                conversation.getStatus(),
                conversation.getLastMessageAt(),
                conversation.getVersion(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                conversation.getOpenclawSessionKey());
    }
}
