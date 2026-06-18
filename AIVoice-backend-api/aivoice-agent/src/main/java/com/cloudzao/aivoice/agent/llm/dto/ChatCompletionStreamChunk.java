package com.cloudzao.aivoice.agent.llm.dto;

import com.cloudzao.aivoice.common.usage.RawUsage;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Optional;

/**
 * OpenAI 兼容的聊天补全流式响应单个 chunk。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatCompletionStreamChunk(
        String id,
        String model,
        List<DeltaChoice> choices,
        RawUsage usage
) {

    public Optional<String> firstDeltaContent() {
        if (choices == null || choices.isEmpty()) {
            return Optional.empty();
        }
        DeltaChoice first = choices.get(0);
        if (first == null || first.delta() == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(first.delta().content());
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DeltaChoice(
            Integer index,
            Delta delta,
            @JsonProperty("finish_reason") String finishReason
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Delta(
            String role,
            String content
    ) {
    }
}
