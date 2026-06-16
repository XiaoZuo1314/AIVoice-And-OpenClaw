package com.cloudzao.aivoice.relay.protocol;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Relay ↔ Bridge 统一 JSON 帧。
 *
 * @param type    消息类型（wire name）
 * @param id      可选关联 id
 * @param ts      时间戳毫秒
 * @param payload 业务载荷
 */
public record BridgeMessage(
        String type,
        String id,
        Long ts,
        JsonNode payload
) {

    public BridgeMessageType messageType() {
        return BridgeMessageType.fromWireName(type);
    }

    public static BridgeMessage of(BridgeMessageType type, JsonNode payload) {
        return new BridgeMessage(type.wireName(), null, System.currentTimeMillis(), payload);
    }

    public static BridgeMessage of(BridgeMessageType type, String id, JsonNode payload) {
        return new BridgeMessage(type.wireName(), id, System.currentTimeMillis(), payload);
    }
}
