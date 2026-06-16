package com.cloudzao.aivoice.relay.protocol;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * BridgeMessage JSON 编解码。
 */
public final class RelayMessageCodec {

    private final ObjectMapper objectMapper;

    public RelayMessageCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String encode(BridgeMessage message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encode bridge message", e);
        }
    }

    public BridgeMessage decode(String json) {
        try {
            return objectMapper.readValue(json, BridgeMessage.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid bridge message JSON", e);
        }
    }

    public <T> T payloadAs(BridgeMessage message, Class<T> type) {
        JsonNode payload = message.payload();
        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException("Message payload is missing for type " + message.type());
        }
        try {
            return objectMapper.treeToValue(payload, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse payload for type " + message.type(), e);
        }
    }

    public JsonNode toJsonNode(Object payload) {
        return objectMapper.valueToTree(payload);
    }
}
