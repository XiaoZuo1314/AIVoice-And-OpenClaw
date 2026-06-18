package com.cloudzao.aivoice.agent.service;

import com.cloudzao.aivoice.agent.controller.dto.ChatRequest;
import com.cloudzao.aivoice.agent.controller.dto.ChatResponse;
import com.cloudzao.aivoice.agent.llm.OpenClawClient;
import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionRequest;
import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionResponse;
import com.cloudzao.aivoice.agent.llm.dto.ChatMessage;
import com.cloudzao.aivoice.common.config.OpenClawProperties;
import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.common.exception.BusinessErrorMessages;
import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.common.web.ApiResponse;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.common.usage.UsageCostCalculator;
import com.cloudzao.aivoice.user.domain.MessageStatus;
import com.cloudzao.aivoice.user.entity.AivoiceChatTurn;
import com.cloudzao.aivoice.user.entity.AivoiceConversation;
import com.cloudzao.aivoice.user.service.ChatTurnService;
import com.cloudzao.aivoice.user.service.ConversationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 聊天业务编排服务（v2.0 隐私优先架构）。
 * <p>
 * 职责：解析/创建会话、调用 {@link OpenClawClient}、将 Token 用量写入 {@link AivoiceChatTurn}。
 * 云不持久化聊天正文；多轮上下文由 OpenClaw 本机 session（{@code user=openclawSessionKey}）维护，
 * 正文由 App 本地存储。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    /** 会话与请求均未指定 system prompt 时的默认人设。 */
    private static final String DEFAULT_SYSTEM_PROMPT =
            "You are AIVoice assistant, a helpful AI bound to the YoooClaw C·ONE companion. "
                    + "Answer concisely in the user's language.";

    private final OpenClawClient client;
    private final OpenClawProperties properties;
    private final ConversationService conversationService;
    private final ChatTurnService chatTurnService;
    private final ConversationTitleService conversationTitleService;
    private final UsageCostCalculator usageCostCalculator;
    private final ObjectMapper objectMapper;

    /**
     * 同步对话：上游一次性返回 reply，落库 turn 用量后响应客户端。
     *
     * @param request 用户消息、可选会话 ID / clientMsgId 等
     * @return 模型回复、六项 usage、conversationId、turnId
     * @throws OpenClawException 上游 Gateway 返回非 2xx 时
     * @throws IllegalArgumentException 用户未鉴权或会话不存在
     */
    public ChatResponse chat(ChatRequest request) {
        ChatContext ctx = prepareChat(request);
        if (ctx.idempotentResponse() != null) {
            return ctx.idempotentResponse();
        }
        try {
            ChatCompletionResponse response = client.chatCompletion(ctx.upstreamRequest());
            String reply = response.firstContent().orElse("");
            String model = response.model() != null ? response.model() : ctx.model();
            TokenUsageDetail usage = withCost(model, response.normalizedUsage() != null
                    ? response.normalizedUsage().toDetail()
                    : null);

            chatTurnService.finishTurn(ctx.turnId(), model, usage);
            conversationService.touchLastMessageAt(ctx.conversationId(), LocalDateTime.now());
            conversationTitleService.maybeGenerateTitle(
                    ctx.userId(), ctx.conversationId(), request.message(), reply);

            return toChatResponse(model, reply, usage, ctx.conversationId(), ctx.turnId());
        } catch (OpenClawException ex) {
            chatTurnService.markError(ctx.turnId(), "GATEWAY_UPSTREAM", ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            chatTurnService.markError(ctx.turnId(), "CHAT_INTERNAL", ex.getMessage());
            throw ex;
        }
    }

    /**
     * 流式对话：首帧 SSE {@code event:meta}，随后逐 chunk 推送纯文本；末帧 usage 落库。
     * <p>
     * 业务/上游异常不向外抛出，统一经 {@code event:error} 帧返回 RFC 7807 风格 JSON 后正常 {@code complete()}。
     *
     * @param request 与同步接口相同
     * @param emitter Spring SSE 发射器
     */
    public void chatStream(ChatRequest request, SseEmitter emitter) {
        try {
            chatStreamInternal(request, emitter);
        } catch (Exception ex) {
            failStream(emitter, ex);
        }
    }

    private void chatStreamInternal(ChatRequest request, SseEmitter emitter) {
        ChatContext ctx = prepareChat(request);
        if (ctx.idempotentResponse() != null) {
            try {
                sendMeta(emitter, ctx.conversationId(), ctx.turnId(), ctx.openclawSessionKey());
                emitter.send(SseEmitter.event().data(ctx.idempotentResponse().reply()));
                emitter.complete();
            } catch (IOException e) {
                log.info("SSE client disconnected during idempotent replay: {}", e.getMessage());
                emitter.complete();
            }
            return;
        }

        try {
            sendMeta(emitter, ctx.conversationId(), ctx.turnId(), ctx.openclawSessionKey());
        } catch (IOException e) {
            chatTurnService.markAborted(ctx.turnId(), e.getMessage());
            log.info("SSE client disconnected before stream start: {}", e.getMessage());
            emitter.complete();
            return;
        }

        StringBuilder buffer = new StringBuilder();
        AtomicReference<TokenUsageDetail> streamUsage = new AtomicReference<>();
        client.chatCompletionStream(
                ctx.upstreamRequest(),
                content -> {
                    buffer.append(content);
                    sendOrFail(emitter, content);
                },
                detail -> streamUsage.set(detail),
                () -> {
                    try {
                        TokenUsageDetail usage = withCost(ctx.model(), streamUsage.get());
                        chatTurnService.finishTurn(ctx.turnId(), ctx.model(), usage);
                        conversationService.touchLastMessageAt(ctx.conversationId(), LocalDateTime.now());
                        conversationTitleService.maybeGenerateTitle(
                                ctx.userId(), ctx.conversationId(), request.message(), buffer.toString());
                        emitter.complete();
                    } catch (Exception e) {
                        failStream(emitter, e);
                    }
                },
                error -> {
                    if (error instanceof OpenClawException ex) {
                        chatTurnService.markError(ctx.turnId(), "GATEWAY_UPSTREAM", ex.getMessage());
                    } else {
                        chatTurnService.markAborted(ctx.turnId(), error.getMessage());
                    }
                    failStream(emitter, error);
                });
    }

    /**
     * 准备一次 chat 的会话、幂等检查、占位 turn 与上游请求体。
     * <p>
     * v2.0 仅拼装 {@code [system?, 当前 user 句]}，不传 DB 历史；{@code user} 字段为 openclawSessionKey。
     *
     * @param request 入参
     * @return 上下文；若 {@code idempotentResponse} 非 null 表示命中幂等，无需再调上游
     */
    private ChatContext prepareChat(ChatRequest request) {
        UUID userId = requireUserId();
        String deviceId = BridgeRoutingContext.getBridgeId();

        AivoiceConversation conversation = resolveConversation(request, userId, deviceId);
        String openclawSessionKey = conversation.getOpenclawSessionKey();

        if (StringUtils.hasText(request.clientMsgId())) {
            Optional<AivoiceChatTurn> existing =
                    chatTurnService.findByClientMsgId(conversation.getId(), request.clientMsgId());
            // 幂等：已完成 turn 直接返回 turnId + usage；reply 由 App 本地缓存
            if (existing.isPresent() && existing.get().getStatus() == MessageStatus.done) {
                AivoiceChatTurn turn = existing.get();
                TokenUsageDetail usage = turnToDetail(turn);
                return new ChatContext(
                        userId,
                        conversation.getId(),
                        turn.getId(),
                        openclawSessionKey,
                        turn.getModel(),
                        null,
                        toChatResponse(turn.getModel(), "", usage, conversation.getId(), turn.getId()));
            }
        }

        String model = StringUtils.hasText(request.model())
                ? request.model()
                : (StringUtils.hasText(conversation.getModel()) ? conversation.getModel() : properties.defaultModel());
        String systemPrompt = resolveSystemPrompt(request, conversation);

        AivoiceChatTurn placeholder = chatTurnService.createPlaceholder(
                conversation.getId(), model, request.clientMsgId());

        List<ChatMessage> messages = new ArrayList<>();
        if (StringUtils.hasText(systemPrompt)) {
            messages.add(ChatMessage.system(systemPrompt));
        }
        messages.add(ChatMessage.user(request.message()));

        ChatCompletionRequest upstream = new ChatCompletionRequest(
                model, messages, Boolean.FALSE, request.temperature(), openclawSessionKey);

        return new ChatContext(
                userId, conversation.getId(), placeholder.getId(), openclawSessionKey, model, upstream, null);
    }

    /**
     * 按请求解析已有会话，或自动创建新会话。
     *
     * @param request  可含 conversationId
     * @param userId   当前用户
     * @param deviceId 当前设备（来自 {@code X-Device-Id}）
     * @return 活跃会话实体
     * @throws IllegalArgumentException {@code CONVERSATION_NOT_FOUND}
     */
    private AivoiceConversation resolveConversation(ChatRequest request, UUID userId, String deviceId) {
        if (request.conversationId() != null) {
            return conversationService.findActive(userId, request.conversationId())
                    .orElseThrow(() -> new IllegalArgumentException("CONVERSATION_NOT_FOUND"));
        }
        return conversationService.create(
                userId,
                deviceId,
                null,
                request.model(),
                request.systemPrompt());
    }

    /** 优先级：请求体 &gt; 会话默认 &gt; 内置默认人设。 */
    private String resolveSystemPrompt(ChatRequest request, AivoiceConversation conversation) {
        if (StringUtils.hasText(request.systemPrompt())) {
            return request.systemPrompt();
        }
        if (StringUtils.hasText(conversation.getSystemPrompt())) {
            return conversation.getSystemPrompt();
        }
        return DEFAULT_SYSTEM_PROMPT;
    }

    /**
     * 从鉴权过滤器写入的 ThreadLocal 取 userId。
     *
     * @return 用户 UUID
     * @throws IllegalArgumentException {@code USER_ID_REQUIRED}
     */
    private UUID requireUserId() {
        UUID userId = BridgeRoutingContext.getUserId();
        if (userId == null) {
            throw new IllegalArgumentException("USER_ID_REQUIRED");
        }
        return userId;
    }

    /** 按模型价目表为用量明细附加 {@code estimatedCostUsd}。 */
    private TokenUsageDetail withCost(String model, TokenUsageDetail usage) {
        return usageCostCalculator.withCost(model, usage);
    }

    /** 将持久化 turn 转为 {@link TokenUsageDetail}。 */
    private static TokenUsageDetail turnToDetail(AivoiceChatTurn turn) {
        return new TokenUsageDetail(
                turn.getInputTokens(),
                turn.getOutputTokens(),
                turn.getCacheReadTokens(),
                turn.getCacheWriteTokens(),
                turn.getTotalTokens(),
                turn.getEstimatedCostUsd());
    }

    /** 组装对外 {@link ChatResponse}。 */
    private static ChatResponse toChatResponse(
            String model,
            String reply,
            TokenUsageDetail usage,
            UUID conversationId,
            UUID turnId) {
        ChatResponse.TokenUsage tokenUsage = usage == null
                ? new ChatResponse.TokenUsage(null, null, null, null, null, null)
                : new ChatResponse.TokenUsage(
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheReadTokens(),
                usage.cacheWriteTokens(),
                usage.totalTokens(),
                usage.estimatedCostUsd());
        return new ChatResponse(model, reply, tokenUsage, conversationId, turnId);
    }

    /** SSE 首帧 meta：conversationId、turnId、openclawSessionKey。 */
    private void sendMeta(SseEmitter emitter, UUID conversationId, UUID turnId, String openclawSessionKey)
            throws IOException {
        String payload = objectMapper.writeValueAsString(
                new StreamMeta(conversationId, turnId, openclawSessionKey));
        emitter.send(SseEmitter.event().name("meta").data(payload));
    }

    /** 推送增量文本；客户端断开时仅结束连接，不抛未捕获异常。 */
    private void sendOrFail(SseEmitter emitter, String content) {
        try {
            emitter.send(SseEmitter.event().data(content));
        } catch (IOException e) {
            log.info("SSE client disconnected, aborting stream: {}", e.getMessage());
            emitter.complete();
        }
    }

    /**
     * 向客户端发送 {@code event:error} 帧（{@link ApiResponse} 结构），并正常关闭 SSE 连接。
     */
    private void failStream(SseEmitter emitter, Throwable error) {
        if (error instanceof IllegalArgumentException) {
            log.info("Chat stream rejected: {}", error.getMessage());
        } else if (!(error instanceof IOException)) {
            log.warn("Chat stream failed: {}", error.getMessage());
        }
        try {
            ApiResponse<?> apiResponse = toStreamApiResponse(error);
            String payload = objectMapper.writeValueAsString(apiResponse);
            emitter.send(SseEmitter.event().name("error").data(payload));
        } catch (IOException io) {
            log.debug("SSE error frame not delivered: {}", io.getMessage());
        }
        emitter.complete();
    }

    /** 将流式路径异常映射为与同步 API 一致的 {@link ApiResponse}。 */
    private static ApiResponse<?> toStreamApiResponse(Throwable error) {
        if (error instanceof OpenClawException ex) {
            BusinessErrorMessages.Resolved resolved = BusinessErrorMessages.resolveOpenClaw(ex);
            HttpStatus mapped = mapUpstreamStatus(ex.getStatus());
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("upstreamStatus", ex.getStatus());
            data.put("upstreamBody", ex.getUpstreamBody());
            return ApiResponse.fail(mapped.value(), resolved.detail(), data);
        }
        if (error instanceof IllegalArgumentException ex) {
            BusinessErrorMessages.Resolved resolved = BusinessErrorMessages.resolveIllegalArgument(ex);
            return ApiResponse.fail(HttpStatus.BAD_REQUEST.value(), resolved.detail());
        }
        BusinessErrorMessages.Resolved resolved = BusinessErrorMessages.resolveGeneric(error);
        return ApiResponse.fail(HttpStatus.INTERNAL_SERVER_ERROR.value(), resolved.detail());
    }

    private static HttpStatus mapUpstreamStatus(int upstream) {
        if (upstream == 401 || upstream == 403 || upstream == 404) {
            return HttpStatus.BAD_GATEWAY;
        }
        if (upstream == 503 || upstream == 504) {
            return HttpStatus.SERVICE_UNAVAILABLE;
        }
        if (upstream >= 500) {
            return HttpStatus.BAD_GATEWAY;
        }
        if (upstream >= 400) {
            return HttpStatus.BAD_REQUEST;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    /** 单次 chat 准备的中间上下文。 */
    private record ChatContext(
            UUID userId,
            UUID conversationId,
            UUID turnId,
            String openclawSessionKey,
            String model,
            ChatCompletionRequest upstreamRequest,
            ChatResponse idempotentResponse
    ) {
    }

    /** SSE meta 帧 JSON 结构。 */
    private record StreamMeta(UUID conversationId, UUID turnId, String openclawSessionKey) {
    }
}
