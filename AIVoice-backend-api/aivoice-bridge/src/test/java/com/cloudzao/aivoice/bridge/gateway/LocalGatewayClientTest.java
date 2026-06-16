package com.cloudzao.aivoice.bridge.gateway;

import com.cloudzao.aivoice.relay.gateway.GatewayHttpClient;
import com.cloudzao.aivoice.relay.gateway.GatewaySseStreamReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class LocalGatewayClientTest {

    private static final String BASE_URL = "http://127.0.0.1:18789";
    private static final String CHAT_PATH = "/v1/chat/completions";
    private static final String MODELS_PATH = "/v1/models";

    @Test
    void chatCompletion_returnsResponse() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(BASE_URL)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer test-token");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GatewayHttpClient client = new GatewayHttpClient(
                builder.build(),
                CHAT_PATH,
                MODELS_PATH,
                new GatewaySseStreamReader(new ObjectMapper()));

        server.expect(requestTo(BASE_URL + CHAT_PATH))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
                .andRespond(withSuccess("""
                        {
                          "model": "openclaw",
                          "choices": [{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
                          "usage": {"prompt_tokens":1,"completion_tokens":2,"total_tokens":3}
                        }
                        """, MediaType.APPLICATION_JSON));

        var response = client.chatCompletion("openclaw", "sys", "hi", null);
        assertThat(response.firstContent()).contains("ok");
        server.verify();
    }

    @Test
    void chatCompletionStream_emitsChunks() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(BASE_URL)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer test-token");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GatewayHttpClient client = new GatewayHttpClient(
                builder.build(),
                CHAT_PATH,
                MODELS_PATH,
                new GatewaySseStreamReader(new ObjectMapper()));

        String sse = """
                data: {"choices":[{"delta":{"content":"Hel"}}]}
                data: {"choices":[{"delta":{"content":"lo"}}]}
                data: [DONE]
                """;
        server.expect(requestTo(BASE_URL + CHAT_PATH))
                .andRespond(withSuccess(sse, MediaType.TEXT_EVENT_STREAM));

        List<String> chunks = new ArrayList<>();
        AtomicBoolean done = new AtomicBoolean(false);
        client.chatCompletionStream("openclaw", null, "hi", null, chunk -> {
            chunks.add(chunk);
            done.set(true);
        });
        assertThat(chunks).containsExactly("Hel", "lo");
        server.verify();
    }
}
