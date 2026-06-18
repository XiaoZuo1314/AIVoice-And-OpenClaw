package com.cloudzao.aivoice.agent.llm;

import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionRequest;
import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionResponse;
import com.cloudzao.aivoice.agent.llm.dto.ChatCompletionStreamChunk;
import com.cloudzao.aivoice.common.config.OpenClawProperties;
import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * 直连 OpenClaw Gateway 的 HTTP 客户端（{@code openclaw.transport=http}）。
 * <p>
 * 支持同步 JSON 与 SSE 流式；流式末帧 usage 经 {@link ChatCompletionStreamChunk} 解析后回调。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "openclaw.transport", havingValue = "http", matchIfMissing = true)
public class OpenClawHttpClient implements OpenClawClient {

    private static final String SSE_DONE_TOKEN = "[DONE]";
    private static final String SSE_DATA_PREFIX = "data:";

    private final RestClient openClawRestClient;
    private final OpenClawProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public ChatCompletionResponse chatCompletion(ChatCompletionRequest request) {
        long startMs = System.currentTimeMillis();
        try {
            ChatCompletionResponse response = openClawRestClient.post()
                    .uri(properties.endpoint().chat())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        String body = readBody(res.getBody());
                        throw new OpenClawException(res.getStatusCode().value(), body);
                    })
                    .body(ChatCompletionResponse.class);
            long elapsed = System.currentTimeMillis() - startMs;
            if (response != null && response.usage() != null) {
                var detail = response.normalizedUsage();
                log.info("OpenClaw chat ok: model={}, latencyMs={}, inputTokens={}, outputTokens={}, totalTokens={}",
                        response.model(), elapsed,
                        detail != null ? detail.inputTokens() : null,
                        detail != null ? detail.outputTokens() : null,
                        detail != null ? detail.totalTokens() : null);
            } else {
                log.info("OpenClaw chat ok: model={}, latencyMs={}, usage=unknown",
                        response != null ? response.model() : "n/a", elapsed);
            }
            return response;
        } catch (OpenClawException e) {
            log.warn("OpenClaw chat upstream error: status={}, body={}", e.getStatus(), e.getUpstreamBody());
            throw e;
        } catch (ResourceAccessException e) {
            log.warn("OpenClaw Gateway unreachable: {}", e.getMessage());
            throw new OpenClawException(503, "OpenClaw Gateway unreachable: " + e.getMessage(), e);
        }
    }

    @Override
    public void chatCompletionStream(
            ChatCompletionRequest request,
            Consumer<String> onContent,
            Consumer<TokenUsageDetail> onUsage,
            Runnable onComplete,
            Consumer<Throwable> onError) {
        long startMs = System.currentTimeMillis();
        ChatCompletionRequest streamRequest = new ChatCompletionRequest(
                request.model(),
                request.messages(),
                Boolean.TRUE,
                request.temperature(),
                request.user());
        try {
            openClawRestClient.post()
                    .uri(properties.endpoint().chat())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .body(streamRequest)
                    .exchange((req, res) -> {
                        if (res.getStatusCode().isError()) {
                            String body = readBody(res.getBody());
                            throw new OpenClawException(res.getStatusCode().value(), body);
                        }
                        consumeSseStream(res.getBody(), onContent, onUsage);
                        return Boolean.TRUE;
                    });
            long elapsed = System.currentTimeMillis() - startMs;
            log.info("OpenClaw chat stream ok: model={}, latencyMs={}", streamRequest.model(), elapsed);
            onComplete.run();
        } catch (OpenClawException e) {
            log.warn("OpenClaw chat stream upstream error: status={}, body={}", e.getStatus(), e.getUpstreamBody());
            onError.accept(e);
        } catch (ResourceAccessException e) {
            log.warn("OpenClaw Gateway unreachable (stream): {}", e.getMessage());
            onError.accept(new OpenClawException(503, "OpenClaw Gateway unreachable: " + e.getMessage(), e));
        } catch (Exception e) {
            log.error("OpenClaw chat stream unexpected error", e);
            onError.accept(new OpenClawException(500, "Stream processing failed: " + e.getMessage(), e));
        }
    }

    /**
     * 消费 SSE 行流：增量 content 立即回调，usage 缓存在末帧或 {@code [DONE]} 时一次性回调。
     */
    private void consumeSseStream(
            InputStream body,
            Consumer<String> onContent,
            Consumer<TokenUsageDetail> onUsage) throws IOException {
        TokenUsageDetail[] lastUsage = {null};
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || !line.startsWith(SSE_DATA_PREFIX)) {
                    continue;
                }
                String payload = line.substring(SSE_DATA_PREFIX.length()).trim();
                if (SSE_DONE_TOKEN.equals(payload)) {
                    if (lastUsage[0] != null && onUsage != null) {
                        onUsage.accept(lastUsage[0]);
                    }
                    return;
                }
                try {
                    ChatCompletionStreamChunk chunk =
                            objectMapper.readValue(payload, ChatCompletionStreamChunk.class);
                    chunk.firstDeltaContent().ifPresent(onContent);
                    if (chunk.usage() != null) {
                        lastUsage[0] = chunk.usage().toDetail();
                    }
                } catch (JsonProcessingException pe) {
                    log.warn("OpenClaw stream chunk parse failed, skip line: {}", payload);
                }
            }
        }
        if (lastUsage[0] != null && onUsage != null) {
            onUsage.accept(lastUsage[0]);
        }
    }

    @Override
    public String listModelsRaw() {
        try {
            return openClawRestClient.get()
                    .uri(properties.endpoint().models())
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        String body = readBody(res.getBody());
                        throw new OpenClawException(res.getStatusCode().value(), body);
                    })
                    .body(String.class);
        } catch (ResourceAccessException e) {
            throw new OpenClawException(503, "OpenClaw Gateway unreachable: " + e.getMessage(), e);
        }
    }

    private String readBody(InputStream in) {
        try {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "<unreadable>";
        }
    }
}
