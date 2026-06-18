package com.cloudzao.aivoice.common.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessErrorMessagesTest {

    @Test
    void resolveIllegalArgument_conversationNotFound_returnsChineseDetail() {
        BusinessErrorMessages.Resolved resolved =
                BusinessErrorMessages.resolveIllegalArgument(new IllegalArgumentException("CONVERSATION_NOT_FOUND"));

        assertThat(resolved.code()).isEqualTo("CONVERSATION_NOT_FOUND");
        assertThat(resolved.detail()).isEqualTo("会话不存在或已删除");
        assertThat(resolved.title()).isEqualTo("资源不存在");
    }

    @Test
    void resolveOpenClaw_bridgeOffline_returnsChineseDetail() {
        BusinessErrorMessages.Resolved resolved =
                BusinessErrorMessages.resolveOpenClaw(new OpenClawException(503, "BRIDGE_OFFLINE"));

        assertThat(resolved.code()).isEqualTo("BRIDGE_OFFLINE");
        assertThat(resolved.detail()).contains("Bridge 未在线");
    }
}
