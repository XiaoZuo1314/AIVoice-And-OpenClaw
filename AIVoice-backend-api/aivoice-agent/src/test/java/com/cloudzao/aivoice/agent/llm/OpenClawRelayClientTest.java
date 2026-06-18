package com.cloudzao.aivoice.agent.llm;

import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionRequest;
import com.cloudzao.aivoice.agent.llm.dto.ChatMessage;
import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.relay.protocol.TaskResultPayload;
import com.cloudzao.aivoice.relay.protocol.TokenUsagePayload;
import com.cloudzao.aivoice.relay.service.RelayTaskDispatcher;
import com.cloudzao.aivoice.user.service.BridgeAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenClawRelayClientTest {

    private RelayTaskDispatcher dispatcher;
    private OpenClawRelayClient client;

    @BeforeEach
    void setUp() {
        dispatcher = mock(RelayTaskDispatcher.class);
        client = new OpenClawRelayClient(dispatcher);
    }

    @Test
    void chatCompletion_mapsRelayResult() {
        TaskResultPayload result = new TaskResultPayload(
                "task-1",
                "openclaw",
                "reply text",
                new TokenUsagePayload(10, 20, 0, 0, 30));
        BridgeRoutingContext.set(BridgeAuthService.LEGACY_USER_ID, "home-pc");
        try {
            when(dispatcher.dispatchChatSync(
                    eq("home-pc"), eq("openclaw"), any(), eq("hi"), isNull(), eq("aivoice:conv:1")))
                    .thenReturn(result);

            ChatCompletionRequest request = new ChatCompletionRequest(
                    "openclaw",
                    List.of(ChatMessage.user("hi")),
                    false,
                    null,
                    "aivoice:conv:1");

            var response = client.chatCompletion(request);
            assertThat(response.firstContent()).contains("reply text");
            assertThat(response.normalizedUsage().totalTokens()).isEqualTo(30);
            assertThat(response.normalizedUsage().inputTokens()).isEqualTo(10);
            assertThat(response.normalizedUsage().outputTokens()).isEqualTo(20);
        } finally {
            BridgeRoutingContext.clear();
        }
    }
}
