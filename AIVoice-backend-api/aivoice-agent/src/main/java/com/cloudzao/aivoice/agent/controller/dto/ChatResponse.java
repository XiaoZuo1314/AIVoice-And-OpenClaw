package com.cloudzao.aivoice.agent.controller.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * 同步对话响应体（v2.0）。
 * <p>
 * {@code reply} 仅随 HTTP 响应返回给客户端，云侧不持久化正文；{@code turnId} 对应用量表主键。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Schema(name = "ChatResponse", description = "同步对话响应体")
public record ChatResponse(

        @Schema(description = "实际响应的模型 / Agent 标识", example = "openclaw")
        String model,

        @Schema(description = "模型回复的纯文本内容", example = "你好，我是 AIVoice 助手……")
        String reply,

        @Schema(description = "本次调用的 Token 用量")
        TokenUsage usage,

        @Schema(description = "所属会话 ID")
        UUID conversationId,

        @Schema(description = "本次 chat turn ID（用量落库主键）")
        UUID turnId
) {

    @Schema(name = "TokenUsage", description = "v2.0 Token 用量明细；上游未返回时全部为 null")
    public record TokenUsage(
            @Schema(description = "输入 Token 数", example = "23")
            Integer inputTokens,

            @Schema(description = "输出 Token 数", example = "41")
            Integer outputTokens,

            @Schema(description = "缓存读取 Token 数", example = "0")
            Integer cacheReadTokens,

            @Schema(description = "缓存写入 Token 数", example = "0")
            Integer cacheWriteTokens,

            @Schema(description = "本次请求 Token 总数", example = "64")
            Integer totalTokens,

            @Schema(description = "估算费用（USD）", example = "0.000120")
            BigDecimal estimatedCostUsd
    ) {
    }
}
