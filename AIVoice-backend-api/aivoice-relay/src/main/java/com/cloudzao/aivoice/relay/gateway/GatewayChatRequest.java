package com.cloudzao.aivoice.relay.gateway;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * OpenAI 兼容聊天补全请求（Gateway HTTP）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GatewayChatRequest(
        String model,
        List<GatewayChatMessage> messages,
        Boolean stream,
        Double temperature,
        String user
) {
}
