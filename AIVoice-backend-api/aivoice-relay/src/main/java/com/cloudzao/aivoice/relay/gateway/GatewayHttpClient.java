package com.cloudzao.aivoice.relay.gateway;

import com.cloudzao.aivoice.common.exception.OpenClawException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 本机 OpenClaw Gateway HTTP 客户端（供 Bridge 调用 loopback）。
 */
public class GatewayHttpClient {

    private final RestClient restClient;
    private final String chatPath;
    private final String modelsPath;
    private final GatewaySseStreamReader sseStreamReader;

    public GatewayHttpClient(
            String baseUrl,
            String token,
            String chatPath,
            String modelsPath,
            Duration connectTimeout,
            Duration readTimeout,
            GatewaySseStreamReader sseStreamReader) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
        this.chatPath = chatPath;
        this.modelsPath = modelsPath;
        this.sseStreamReader = sseStreamReader;
    }

    /** 供单元测试注入 MockRestServiceServer 绑定的 RestClient。 */
    public GatewayHttpClient(
            RestClient restClient,
            String chatPath,
            String modelsPath,
            GatewaySseStreamReader sseStreamReader) {
        this.restClient = restClient;
        this.chatPath = chatPath;
        this.modelsPath = modelsPath;
        this.sseStreamReader = sseStreamReader;
    }

    public GatewayChatResponse chatCompletion(
            String model,
            String systemPrompt,
            String userMessage,
            Double temperature) {
        GatewayChatRequest request = buildRequest(model, systemPrompt, userMessage, false, temperature);
        try {
            return restClient.post()
                    .uri(chatPath)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        throw new OpenClawException(res.getStatusCode().value(), readBody(res.getBody()));
                    })
                    .body(GatewayChatResponse.class);
        } catch (ResourceAccessException e) {
            throw new OpenClawException(503, "OpenClaw Gateway unreachable: " + e.getMessage(), e);
        }
    }

    public void chatCompletionStream(
            String model,
            String systemPrompt,
            String userMessage,
            Double temperature,
            Consumer<String> onContent) {
        GatewayChatRequest request = buildRequest(model, systemPrompt, userMessage, true, temperature);
        try {
            restClient.post()
                    .uri(chatPath)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .body(request)
                    .exchange((req, res) -> {
                        if (res.getStatusCode().isError()) {
                            throw new OpenClawException(res.getStatusCode().value(), readBody(res.getBody()));
                        }
                        sseStreamReader.consume(res.getBody(), onContent);
                        return Boolean.TRUE;
                    });
        } catch (OpenClawException e) {
            throw e;
        } catch (ResourceAccessException e) {
            throw new OpenClawException(503, "OpenClaw Gateway unreachable: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new OpenClawException(500, "Stream processing failed: " + e.getMessage(), e);
        }
    }

    public String listModelsRaw() {
        try {
            return restClient.get()
                    .uri(modelsPath)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        throw new OpenClawException(res.getStatusCode().value(), readBody(res.getBody()));
                    })
                    .body(String.class);
        } catch (ResourceAccessException e) {
            throw new OpenClawException(503, "OpenClaw Gateway unreachable: " + e.getMessage(), e);
        }
    }

    private GatewayChatRequest buildRequest(
            String model,
            String systemPrompt,
            String userMessage,
            boolean stream,
            Double temperature) {
        List<GatewayChatMessage> messages = new ArrayList<>(2);
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(GatewayChatMessage.system(systemPrompt));
        }
        messages.add(GatewayChatMessage.user(userMessage));
        return new GatewayChatRequest(model, messages, stream, temperature);
    }

    private String readBody(InputStream in) {
        try {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "<unreadable>";
        }
    }
}
