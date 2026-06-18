package com.cloudzao.aivoice.agent.llm;

import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionRequest;
import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionResponse;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;

import java.util.function.Consumer;

/**
 * OpenClaw 客户端抽象：直连 HTTP 或经 Relay→Bridge 路由。
 * <p>
 * v2.0：{@link com.cloudzao.aivoice.agent.llm.dto.ChatCompletionRequest#user()} 承载
 * {@code openclawSessionKey}，由 Gateway 维护会话上下文。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
public interface OpenClawClient {

    /**
     * 同步聊天补全。
     *
     * @param request 含 messages、model、user（session key）等
     * @return 完整响应，含 reply 与 usage
     */
    ChatCompletionResponse chatCompletion(ChatCompletionRequest request);

    /**
     * 流式聊天补全；末帧或 {@code [DONE]} 前回调 {@code onUsage}。
     *
     * @param request    请求体；内部会将 {@code stream} 置为 true
     * @param onContent  增量文本片段
     * @param onUsage    流结束时的 Token 用量（可能为 null）
     * @param onComplete 正常结束
     * @param onError    上游或网络异常
     */
    void chatCompletionStream(
            ChatCompletionRequest request,
            Consumer<String> onContent,
            Consumer<TokenUsageDetail> onUsage,
            Runnable onComplete,
            Consumer<Throwable> onError);

    /**
     * 探测 Gateway 模型列表（原始 JSON 字符串）。
     *
     * @return Gateway {@code /v1/models} 响应体
     */
    String listModelsRaw();
}
