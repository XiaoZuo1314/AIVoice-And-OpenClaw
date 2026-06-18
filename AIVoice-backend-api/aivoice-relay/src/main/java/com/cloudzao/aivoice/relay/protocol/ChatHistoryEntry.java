package com.cloudzao.aivoice.relay.protocol;

/**
 * OpenClaw 历史消息条目（Relay → Bridge → Gateway）。
 */
public record ChatHistoryEntry(String role, String content) {
}
