package com.cloudzao.aivoice.agent.llm;

import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionRequest;
import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionResponse;
import com.cloudzao.aivoice.agent.llm.dto.ChatMessage;
import com.cloudzao.aivoice.agent.llm.dto.Usage;
import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.common.config.OpenClawProperties;
import com.cloudzao.aivoice.relay.protocol.TaskResultPayload;
import com.cloudzao.aivoice.relay.service.RelayTaskDispatcher;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.function.Consumer;

/**
 * 通过 Relay → Bridge → 本地 OpenClaw Gateway 的 OpenClaw 客户端实现。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "openclaw.transport", havingValue = "relay")
public class OpenClawRelayClient implements OpenClawClient {

    private final RelayTaskDispatcher relayTaskDispatcher;
    private final OpenClawProperties properties;

    @Override
    public ChatCompletionResponse chatCompletion(ChatCompletionRequest request) {
        String bridgeId = requireBridgeId();
        String model = request.model();
        String systemPrompt = extractSystemPrompt(request);
        String userMessage = extractUserMessage(request);
        TaskResultPayload result = relayTaskDispatcher.dispatchChatSync(
                bridgeId, model, systemPrompt, userMessage, request.temperature());
        return toChatCompletionResponse(result);
    }

    @Override
    public void chatCompletionStream(
            ChatCompletionRequest request,
            Consumer<String> onContent,
            Runnable onComplete,
            Consumer<Throwable> onError) {
        String bridgeId = requireBridgeId();
        String model = request.model();
        String systemPrompt = extractSystemPrompt(request);
        String userMessage = extractUserMessage(request);
        relayTaskDispatcher.dispatchChatStream(
                bridgeId, model, systemPrompt, userMessage, request.temperature(),
                onContent, onComplete, onError);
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
        Usage usage = null;
        if (result.usage() != null) {
            usage = new Usage(
                    result.usage().promptTokens(),
                    result.usage().completionTokens(),
                    result.usage().totalTokens());
        }
        ChatMessage assistant = ChatMessage.assistant(result.reply() != null ? result.reply() : "");
        ChatCompletionResponse.Choice choice =
                new ChatCompletionResponse.Choice(0, assistant, "stop");
        return new ChatCompletionResponse(null, result.model(), List.of(choice), usage);
    }

    private String extractSystemPrompt(ChatCompletionRequest request) {
        if (request.messages() == null) {
            return null;
        }
        return request.messages().stream()
                .filter(m -> m != null && "system".equals(m.role()))
                .map(ChatMessage::content)
                .findFirst()
                .orElse(null);
    }

    private String extractUserMessage(ChatCompletionRequest request) {
        if (request.messages() == null) {
            return "";
        }
        return request.messages().stream()
                .filter(m -> m != null && "user".equals(m.role()))
                .map(ChatMessage::content)
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse("");
    }
}
