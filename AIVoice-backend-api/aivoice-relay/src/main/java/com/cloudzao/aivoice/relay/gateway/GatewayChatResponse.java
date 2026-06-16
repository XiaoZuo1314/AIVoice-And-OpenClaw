package com.cloudzao.aivoice.relay.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Optional;

/**
 * OpenAI 兼容聊天补全响应（Gateway HTTP）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GatewayChatResponse(
        String id,
        String model,
        List<Choice> choices,
        Usage usage
) {

    public Optional<String> firstContent() {
        if (choices == null || choices.isEmpty()) {
            return Optional.empty();
        }
        Choice first = choices.get(0);
        if (first == null || first.message() == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(first.message().content());
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Choice(
            Integer index,
            GatewayChatMessage message,
            @JsonProperty("finish_reason") String finishReason
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Usage(
            @JsonProperty("prompt_tokens") Integer promptTokens,
            @JsonProperty("completion_tokens") Integer completionTokens,
            @JsonProperty("total_tokens") Integer totalTokens
    ) {
    }
}
