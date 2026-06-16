package com.cloudzao.aivoice.relay.config;

import com.cloudzao.aivoice.relay.protocol.RelayMessageCodec;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Relay 模块自动配置。
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(RelayProperties.class)
@ConditionalOnProperty(prefix = "aivoice.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class RelayAutoConfiguration {

    private final RelayProperties properties;

    @PostConstruct
    void validate() {
        if (!StringUtils.hasText(properties.websocketPath())) {
            throw new IllegalStateException("aivoice.relay.websocket-path must not be empty");
        }
        if (properties.isLegacyMode()) {
            if (!StringUtils.hasText(properties.bridgeToken())) {
                throw new IllegalStateException(
                        "aivoice.relay.bridge-token must not be empty when legacy-mode is enabled");
            }
            if (!StringUtils.hasText(properties.defaultBridgeId())) {
                throw new IllegalStateException("aivoice.relay.default-bridge-id must not be empty when legacy-mode");
            }
        }
        if (properties.taskTimeout() == null || properties.streamTimeout() == null
                || properties.heartbeatInterval() == null) {
            throw new IllegalStateException("aivoice.relay task/stream/heartbeat timeouts must be set");
        }
        log.info("Relay configured: path={}, legacyMode={}, defaultBridgeId={}, taskTimeout={}, streamTimeout={}",
                properties.websocketPath(), properties.isLegacyMode(), properties.defaultBridgeId(),
                properties.taskTimeout(), properties.streamTimeout());
    }

    @Bean
    public RelayMessageCodec relayMessageCodec(ObjectMapper objectMapper) {
        return new RelayMessageCodec(objectMapper);
    }
}
