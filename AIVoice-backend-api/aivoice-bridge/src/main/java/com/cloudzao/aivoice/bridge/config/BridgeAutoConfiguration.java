package com.cloudzao.aivoice.bridge.config;

import com.cloudzao.aivoice.bridge.client.BridgeConnectionManager;
import com.cloudzao.aivoice.bridge.handler.BridgeTaskHandler;
import com.cloudzao.aivoice.bridge.service.LocalGatewayClient;
import com.cloudzao.aivoice.relay.gateway.GatewayHttpClient;
import com.cloudzao.aivoice.relay.gateway.GatewaySseStreamReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Bridge 模块配置。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class BridgeAutoConfiguration {

    private final Environment environment;
    private final ObjectMapper objectMapper;

    @Bean
    public BridgeProperties bridgeProperties() {
        BridgeFileConfig file = BridgeConfigLoader.load(objectMapper);
        String deviceId = BridgePropertyResolver.resolve(
                environment, "AIVOICE_DEVICE_ID",
                file != null ? firstNonBlank(file.deviceId(), file.bridgeId()) : null,
                null);
        if (!StringUtils.hasText(deviceId)) {
            throw new IllegalStateException(
                    "aivoice.bridge.device-id must not be empty; set config.json deviceId or AIVOICE_DEVICE_ID");
        }

        return new BridgeProperties(
                BridgePropertyResolver.resolve(
                        environment, "AIVOICE_RELAY_URL",
                        file != null ? file.relayUrl() : null,
                        "ws://127.0.0.1:18080/api/v1/relay/bridge"),
                BridgePropertyResolver.resolve(
                        environment, "AIVOICE_BRIDGE_TOKEN",
                        file != null ? file.apiKey() : null,
                        ""),
                deviceId.trim(),
                BridgePropertyResolver.resolve(
                        environment, "OPENCLAW_GATEWAY_URL",
                        file != null ? file.localGatewayUrl() : null,
                        "http://127.0.0.1:18789"),
                BridgePropertyResolver.resolve(
                        environment, "OPENCLAW_GATEWAY_TOKEN",
                        file != null ? file.localGatewayToken() : null,
                        ""),
                "/v1/chat/completions",
                "/v1/models",
                Duration.ofSeconds(5),
                Duration.ofSeconds(120),
                Duration.ofSeconds(1),
                Duration.ofSeconds(30),
                BridgePropertyResolver.resolve(environment, "AIVOICE_BRIDGE_PLATFORM", null, "windows"),
                "0.0.1-SNAPSHOT");
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (StringUtils.hasText(primary)) {
            return primary;
        }
        return fallback;
    }

    @Bean
    BridgePropertiesValidator bridgePropertiesValidator(BridgeProperties properties) {
        return new BridgePropertiesValidator(properties);
    }

    @Bean
    public GatewaySseStreamReader gatewaySseStreamReader() {
        return new GatewaySseStreamReader(objectMapper);
    }

    @Bean
    public GatewayHttpClient bridgeGatewayHttpClient(
            BridgeProperties properties,
            GatewaySseStreamReader sseStreamReader) {
        return new GatewayHttpClient(
                properties.localGatewayUrl(),
                properties.localGatewayToken(),
                properties.chatPath(),
                properties.modelsPath(),
                properties.connectTimeout(),
                properties.readTimeout(),
                sseStreamReader);
    }

    @Bean
    public LocalGatewayClient localGatewayClient(GatewayHttpClient bridgeGatewayHttpClient) {
        return new LocalGatewayClient(bridgeGatewayHttpClient);
    }

    @Bean
    public BridgeTaskHandler bridgeTaskHandler(LocalGatewayClient localGatewayClient) {
        return new BridgeTaskHandler(localGatewayClient);
    }

    @Bean
    public BridgeConnectionManager bridgeConnectionManager(
            BridgeProperties properties,
            BridgeTaskHandler bridgeTaskHandler) {
        return new BridgeConnectionManager(properties, bridgeTaskHandler, objectMapper);
    }

    @Slf4j
    static class BridgePropertiesValidator {
        BridgePropertiesValidator(BridgeProperties properties) {
            if (!StringUtils.hasText(properties.relayUrl())) {
                throw new IllegalStateException("aivoice.bridge.relay-url must not be empty");
            }
            if (!StringUtils.hasText(properties.bridgeToken())) {
                throw new IllegalStateException("aivoice.bridge.bridge-token must not be empty");
            }
            if (!StringUtils.hasText(properties.deviceId())) {
                throw new IllegalStateException("aivoice.bridge.device-id must not be empty");
            }
            if (!StringUtils.hasText(properties.localGatewayUrl())) {
                throw new IllegalStateException("aivoice.bridge.local-gateway-url must not be empty");
            }
            if (!StringUtils.hasText(properties.localGatewayToken())) {
                throw new IllegalStateException("aivoice.bridge.local-gateway-token must not be empty");
            }
            log.info("Bridge configured: relayUrl={}, deviceId={}, localGateway={}",
                    properties.relayUrl(), properties.deviceId(), properties.localGatewayUrl());
        }
    }
}
