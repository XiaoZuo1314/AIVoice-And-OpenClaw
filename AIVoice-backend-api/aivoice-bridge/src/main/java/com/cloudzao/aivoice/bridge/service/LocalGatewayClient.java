package com.cloudzao.aivoice.bridge.service;

import com.cloudzao.aivoice.relay.gateway.GatewayChatResponse;
import com.cloudzao.aivoice.relay.gateway.GatewayHttpClient;
import com.cloudzao.aivoice.relay.protocol.TokenUsagePayload;
import lombok.RequiredArgsConstructor;

import java.util.function.Consumer;

/**
 * 封装对本机 OpenClaw Gateway 的 HTTP 调用。
 */
@RequiredArgsConstructor
public class LocalGatewayClient {

    private final GatewayHttpClient gatewayHttpClient;

    public GatewayChatResult chatSync(String model, String systemPrompt, String message, Double temperature) {
        GatewayChatResponse response = gatewayHttpClient.chatCompletion(model, systemPrompt, message, temperature);
        String reply = response != null ? response.firstContent().orElse("") : "";
        String responseModel = response != null ? response.model() : model;
        TokenUsagePayload usage = null;
        if (response != null && response.usage() != null) {
            usage = new TokenUsagePayload(
                    response.usage().promptTokens(),
                    response.usage().completionTokens(),
                    response.usage().totalTokens());
        }
        return new GatewayChatResult(responseModel, reply, usage);
    }

    public void chatStream(
            String model,
            String systemPrompt,
            String message,
            Double temperature,
            Consumer<String> onContent) {
        gatewayHttpClient.chatCompletionStream(model, systemPrompt, message, temperature, onContent);
    }

    public String listModelsRaw() {
        return gatewayHttpClient.listModelsRaw();
    }

    public record GatewayChatResult(
            String model,
            String reply,
            TokenUsagePayload usage
    ) {
    }
}
