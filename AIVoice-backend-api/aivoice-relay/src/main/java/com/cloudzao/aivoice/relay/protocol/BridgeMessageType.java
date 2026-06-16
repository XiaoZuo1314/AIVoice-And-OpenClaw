package com.cloudzao.aivoice.relay.protocol;

/**
 * AIVoice Relay Protocol v1 消息类型。
 */
public enum BridgeMessageType {

    BRIDGE_HELLO("bridge.hello"),
    BRIDGE_HELLO_OK("bridge.hello.ok"),
    BRIDGE_HELLO_REJECT("bridge.hello.reject"),
    PING("ping"),
    PONG("pong"),
    TASK_CHAT("task.chat"),
    TASK_CHUNK("task.chunk"),
    TASK_RESULT("task.result"),
    TASK_DONE("task.done"),
    TASK_ERROR("task.error"),
    TASK_MODELS("task.models"),
    TASK_MODELS_RESULT("task.models.result");

    private final String wireName;

    BridgeMessageType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    public static BridgeMessageType fromWireName(String wireName) {
        for (BridgeMessageType type : values()) {
            if (type.wireName.equals(wireName)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown bridge message type: " + wireName);
    }
}
