package com.cloudzao.aivoice.relay.service;

import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.protocol.BridgeMessage;
import com.cloudzao.aivoice.relay.protocol.BridgeMessageType;
import com.cloudzao.aivoice.relay.protocol.RelayMessageCodec;
import com.cloudzao.aivoice.relay.protocol.TaskChatPayload;
import com.cloudzao.aivoice.relay.protocol.TaskResultPayload;
import com.cloudzao.aivoice.relay.protocol.TokenUsagePayload;
import com.cloudzao.aivoice.relay.session.BridgeSession;
import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import com.cloudzao.aivoice.user.service.BridgeAuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RelayTaskDispatcherTest {

    private BridgeSessionRegistry registry;
    private RelayTaskDispatcher dispatcher;
    private RelayMessageCodec codec;
    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        RelayProperties properties = new RelayProperties(
                true,
                "/api/v1/relay/bridge",
                "token",
                "home-pc",
                false,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                Duration.ofSeconds(30));
        registry = new BridgeSessionRegistry();
        codec = new RelayMessageCodec(new ObjectMapper());
        dispatcher = new RelayTaskDispatcher(registry, properties, codec);
        executor = Executors.newSingleThreadExecutor();
    }

    @Test
    void dispatchChatSync_throws503_whenBridgeOffline() {
        assertThatThrownBy(() -> dispatcher.dispatchChatSync(
                "home-pc", "openclaw", "system", "hi", null))
                .isInstanceOf(OpenClawException.class)
                .extracting(ex -> ((OpenClawException) ex).getStatus())
                .isEqualTo(503);
    }

    @Test
    void dispatchChatSync_returnsReply_whenBridgeResponds() throws Exception {
        BridgeSession bridge = registerCapturingBridge();
        executor.submit(() -> {
            try {
                TaskResultPayload result = dispatcher.dispatchChatSync(
                        "home-pc", "openclaw", "system", "hi", null);
                assertThat(result.reply()).isEqualTo("hello from bridge");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).get();
    }

    private BridgeSession registerCapturingBridge() throws Exception {
        WebSocketSession ws = mock(WebSocketSession.class);
        when(ws.isOpen()).thenReturn(true);
        BridgeSession session = new BridgeSession("home-pc", BridgeAuthService.LEGACY_USER_ID, ws);
        session.markAuthenticated();
        registry.register(session);
        doAnswer(invocation -> {
            String payload = ((TextMessage) invocation.getArgument(0)).getPayload();
            BridgeMessage message = codec.decode(payload);
            if (message.messageType() == BridgeMessageType.TASK_CHAT) {
                TaskChatPayload task = codec.payloadAs(message, TaskChatPayload.class);
                TaskResultPayload result = new TaskResultPayload(
                        task.taskId(),
                        "openclaw",
                        "hello from bridge",
                        new TokenUsagePayload(1, 2, 3));
                dispatcher.handleBridgeMessage(session, BridgeMessage.of(
                        BridgeMessageType.TASK_RESULT, codec.toJsonNode(result)));
            }
            return null;
        }).when(ws).sendMessage(any(TextMessage.class));
        return session;
    }
}
