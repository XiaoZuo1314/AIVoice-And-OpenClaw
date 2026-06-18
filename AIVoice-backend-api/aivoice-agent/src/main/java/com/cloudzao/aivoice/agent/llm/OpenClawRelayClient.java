package com.cloudzao.aivoice.agent.llm;

import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionRequest;
import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionResponse;
import com.cloudzao.aivoice.agent.llm.dto.ChatMessage;
import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.common.usage.RawUsage;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.relay.protocol.TaskResultPayload;
import com.cloudzao.aivoice.relay.protocol.TokenUsagePayload;
import com.cloudzao.aivoice.relay.service.RelayTaskDispatcher;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.function.Consumer;

/**
 * 经 Relay → Bridge → 本地 OpenClaw Gateway 的客户端（{@code openclaw.transport=relay}）。
 * <p>
 * 从 {@link BridgeRoutingContext} 取 bridgeId，将 {@code request.user()} 作为 session key 下发。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "openclaw.transport", havingValue = "relay")
public class OpenClawRelayClient implements OpenClawClient {

    private final RelayTaskDispatcher relayTaskDispatcher;

    @Override
    public ChatCompletionResponse chatCompletion(ChatCompletionRequest request) {
        String bridgeId = requireBridgeId();
        ParsedMessages parsed = parseMessages(request);
        TaskResultPayload result = relayTaskDispatcher.dispatchChatSync(
                bridgeId,
                request.model(),
                parsed.systemPrompt(),
                parsed.userMessage(),
                request.temperature(),
                request.user());
        return toChatCompletionResponse(result);
    }

    @Override
    public void chatCompletionStream(
            ChatCompletionRequest request,
            Consumer<String> onContent,
            Consumer<TokenUsageDetail> onUsage,
            Runnable onComplete,
            Consumer<Throwable> onError) {
        String bridgeId = requireBridgeId();
        ParsedMessages parsed = parseMessages(request);
        relayTaskDispatcher.dispatchChatStream(
                bridgeId,
                request.model(),
                parsed.systemPrompt(),
                parsed.userMessage(),
                request.temperature(),
                request.user(),
                onContent,
                onUsage,
                onComplete,
                onError);
    }

    @Override
    public String listModelsRaw() {
        return relayTaskDispatcher.dispatchModelsProbe(requireBridgeId());
    }

    private String requireBridgeId() {
        String bridgeId = BridgeRoutingContext.getBridgeId();
        if (!StringUtils.hasText(bridgeId)) {
            throw new OpenClawException(400, "BRIDGE_ID_REQUIRED");
        }
        return bridgeId;
    }

    private ChatCompletionResponse toChatCompletionResponse(TaskResultPayload result) {
        RawUsage usage = toRawUsage(result.usage());
        ChatMessage assistant = ChatMessage.assistant(result.reply() != null ? result.reply() : "");
        ChatCompletionResponse.Choice choice =
                new ChatCompletionResponse.Choice(0, assistant, "stop");
        return new ChatCompletionResponse(null, result.model(), List.of(choice), usage);
    }

    private static RawUsage toRawUsage(TokenUsagePayload usage) {
        if (usage == null) {
            return null;
        }
        return new RawUsage(
                null,
                null,
                usage.totalTokens(),
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheReadTokens(),
                usage.cacheWriteTokens(),
                null);
    }

    /**
     * 从 messages 提取 system 与最后一条 user 正文（v2.0 云侧不再拼装历史）。
     */
    private ParsedMessages parseMessages(ChatCompletionRequest request) {
        if (request.messages() == null || request.messages().isEmpty()) {
            return new ParsedMessages(null, "");
        }
        String systemPrompt = null;
        String userMessage = "";
        for (ChatMessage message : request.messages()) {
            if (message == null || message.role() == null) {
                continue;
            }
            if ("system".equals(message.role()) && systemPrompt == null) {
                systemPrompt = message.content();
            } else if ("user".equals(message.role())) {
                userMessage = message.content() != null ? message.content() : "";
            }
        }
        return new ParsedMessages(systemPrompt, userMessage);
    }

    /** Relay 任务解析结果：system prompt + 当前用户句。 */
    private record ParsedMessages(String systemPrompt, String userMessage) {
    }
}
