package com.cloudzao.aivoice.relay.gateway;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * 解析 OpenClaw Gateway SSE 流（{@code data:} 行 + {@code [DONE]}）。
 */
public final class GatewaySseStreamReader {

    private static final String SSE_DONE_TOKEN = "[DONE]";
    private static final String SSE_DATA_PREFIX = "data:";

    private final ObjectMapper objectMapper;

    public GatewaySseStreamReader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void consume(InputStream body, Consumer<String> onContent) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || !line.startsWith(SSE_DATA_PREFIX)) {
                    continue;
                }
                String payload = line.substring(SSE_DATA_PREFIX.length()).trim();
                if (SSE_DONE_TOKEN.equals(payload)) {
                    return;
                }
                try {
                    GatewayStreamChunk chunk = objectMapper.readValue(payload, GatewayStreamChunk.class);
                    chunk.firstDeltaContent().ifPresent(onContent);
                } catch (JsonProcessingException ignored) {
                    // skip malformed line
                }
            }
        }
    }
}
