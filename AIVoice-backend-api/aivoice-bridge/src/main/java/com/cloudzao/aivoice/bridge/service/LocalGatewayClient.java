package com.cloudzao.aivoice.bridge.service;

import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.relay.gateway.GatewayChatResponse;
import com.cloudzao.aivoice.relay.gateway.GatewayHttpClient;
import com.cloudzao.aivoice.relay.protocol.TokenUsagePayload;
import lombok.RequiredArgsConstructor;

import java.util.function.Consumer;

/**
 * Bridge 对本机 OpenClaw Gateway 的薄封装。
 * <p>
 * 将 {@link GatewayChatResponse} 转为 Relay 协议所需的 {@link TokenUsagePayload}。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@RequiredArgsConstructor
public class LocalGatewayClient {

    private final GatewayHttpClient gatewayHttpClient;

    /**
     * 同步聊天并归一化 usage 为 Relay 协议载荷。
     *
     * @param openclawSessionKey Gateway {@code user} 会话键
     * @return 模型、回复与 usage
     */
    public GatewayChatResult chatSync(
            String model,
            String systemPrompt,
            String message,
            Double temperature,
            String openclawSessionKey) {
        GatewayChatResponse response = gatewayHttpClient.chatCompletion(
                model, systemPrompt, message, temperature, openclawSessionKey);
        String reply = response != null ? response.firstContent().orElse("") : "";
        String responseModel = response != null ? response.model() : model;
        TokenUsagePayload usage = TokenUsagePayload.fromDetail(
                response != null ? response.usageDetail() : null);
        return new GatewayChatResult(responseModel, reply, usage);
    }

    /**
     * 流式聊天；{@code onUsage} 在 SSE 末帧触发。
     *
     * @param openclawSessionKey 会话键
     * @param onContent          增量文本回调
     * @param onUsage            末帧用量回调
     */
    public void chatStream(
            String model,
            String systemPrompt,
            String message,
            Double temperature,
            String openclawSessionKey,
            Consumer<String> onContent,
            Consumer<TokenUsageDetail> onUsage) {
        gatewayHttpClient.chatCompletionStream(
                model, systemPrompt, message, temperature, openclawSessionKey, onContent, onUsage);
    }

    public String listModelsRaw() {
        return gatewayHttpClient.listModelsRaw();
    }

    /**
     * 同步调用结果：模型名、回复正文、六项 usage（协议层不含费用）。
     *
     * @param model  响应模型
     * @param reply  助手正文
     * @param usage  Token 明细，上游未返回时为 null
     */
    public record GatewayChatResult(
            String model,
            String reply,
            TokenUsagePayload usage
    ) {
    }
}
