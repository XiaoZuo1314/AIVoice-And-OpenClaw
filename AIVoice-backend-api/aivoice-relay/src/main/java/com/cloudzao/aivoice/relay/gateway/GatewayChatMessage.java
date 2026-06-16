package com.cloudzao.aivoice.relay.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Optional;

/**
 * OpenAI 兼容聊天消息（Gateway HTTP 调用用）。
 */
public record GatewayChatMessage(String role, String content) {

    public static GatewayChatMessage system(String content) {
        return new GatewayChatMessage("system", content);
    }

    public static GatewayChatMessage user(String content) {
        return new GatewayChatMessage("user", content);
    }
}
