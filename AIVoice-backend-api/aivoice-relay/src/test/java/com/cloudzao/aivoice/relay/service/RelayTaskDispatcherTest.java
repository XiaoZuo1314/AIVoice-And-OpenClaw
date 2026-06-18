package com.cloudzao.aivoice.relay.service;

import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.protocol.BridgeMessage;
import com.cloudzao.aivoice.relay.protocol.BridgeMessageType;
import com.cloudzao.aivoice.relay.protocol.RelayMessageCodec;
import com.cloudzao.aivoice.relay.protocol.TaskChatPayload;
import com.cloudzao.aivoice.relay.protocol.TaskDonePayload;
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
import java.util.concurrent.atomic.AtomicReference;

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
                "home-pc", "openclaw", "system", "hi", null, "aivoice:conv:1"))
                .isInstanceOf(OpenClawException.class)
                .extracting(ex -> ((OpenClawException) ex).getStatus())
                .isEqualTo(503);
    }

    @Test
    void dispatchChatSync_returnsReply_whenBridgeResponds() throws Exception {
        registerCapturingBridge(false);
        executor.submit(() -> {
            try {
                TaskResultPayload result = dispatcher.dispatchChatSync(
                        "home-pc", "openclaw", "system", "hi", null, "aivoice:conv:1");
                assertThat(result.reply()).isEqualTo("hello from bridge");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).get();
    }

    @Test
    void dispatchChatStream_passesUsageOnDone() throws Exception {
        registerCapturingBridge(true);
        AtomicReference<Integer> totalTokens = new AtomicReference<>();
        executor.submit(() -> {
            try {
                dispatcher.dispatchChatStream(
                        "home-pc",
                        "openclaw",
                        null,
                        "hi",
                        null,
                        "aivoice:conv:1",
                        chunk -> {
                        },
                        usage -> totalTokens.set(usage.totalTokens()),
                        () -> {
                        },
                        error -> {
                            throw new RuntimeException(error);
                        });
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).get();
        assertThat(totalTokens.get()).isEqualTo(42);
    }

    private void registerCapturingBridge(boolean stream) throws Exception {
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
                if (stream) {
                    TaskDonePayload done = new TaskDonePayload(
                            task.taskId(),
                            "openclaw",
                            new TokenUsagePayload(10, 20, 0, 0, 42));
                    dispatcher.handleBridgeMessage(session, BridgeMessage.of(
                            BridgeMessageType.TASK_DONE, codec.toJsonNode(done)));
                } else {
                    TaskResultPayload result = new TaskResultPayload(
                            task.taskId(),
                            "openclaw",
                            "hello from bridge",
                            new TokenUsagePayload(1, 2, 0, 0, 3));
                    dispatcher.handleBridgeMessage(session, BridgeMessage.of(
                            BridgeMessageType.TASK_RESULT, codec.toJsonNode(result)));
                }
            }
            return null;
        }).when(ws).sendMessage(any(TextMessage.class));
    }
}
