package com.cloudzao.aivoice.agent.health;

import com.cloudzao.aivoice.agent.llm.OpenClawClient;
import com.cloudzao.aivoice.common.config.OpenClawProperties;
import com.cloudzao.aivoice.common.exception.OpenClawException;
import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * OpenClaw 网关连通性健康指示器。
 */
@Slf4j
@Component("openclaw")
@RequiredArgsConstructor
public class OpenClawHealthIndicator implements HealthIndicator {

    private final OpenClawClient client;
    private final OpenClawProperties properties;
    private final ObjectProvider<BridgeSessionRegistry> bridgeSessionRegistry;
    private final ObjectProvider<RelayProperties> relayProperties;

    @Override
    public Health health() {
        String transport = resolveTransport();
        long start = System.currentTimeMillis();
        try {
            if ("relay".equals(transport)) {
                RelayProperties relay = relayProperties.getIfAvailable();
                BridgeSessionRegistry registry = bridgeSessionRegistry.getIfAvailable();
                if (relay == null || registry == null) {
                    return Health.down()
                            .withDetail("transport", "relay")
                            .withDetail("error", "RELAY_NOT_CONFIGURED")
                            .build();
                }
                var sessions = registry.authenticatedSessions();
                if (sessions.isEmpty()) {
                    return Health.down()
                            .withDetail("transport", "relay")
                            .withDetail("bridgeConnected", false)
                            .withDetail("onlineBridgeCount", 0)
                            .withDetail("error", "BRIDGE_OFFLINE")
                            .build();
                }
            }
            String body;
            if ("relay".equals(transport)) {
                BridgeSessionRegistry registry = bridgeSessionRegistry.getIfAvailable();
                var session = registry.authenticatedSessions().iterator().next();
                com.cloudzao.aivoice.common.context.BridgeRoutingContext.set(
                        session.getUserId(), session.getBridgeId());
                try {
                    body = client.listModelsRaw();
                } finally {
                    com.cloudzao.aivoice.common.context.BridgeRoutingContext.clear();
                }
            } else {
                body = client.listModelsRaw();
            }
            long latency = System.currentTimeMillis() - start;
            Health.Builder builder = Health.up()
                    .withDetail("transport", transport)
                    .withDetail("latencyMs", latency)
                    .withDetail("responseSize", body == null ? 0 : body.length());
            if ("relay".equals(transport)) {
                BridgeSessionRegistry registry = bridgeSessionRegistry.getIfAvailable();
                if (registry != null) {
                    builder.withDetail("bridgeConnected", true)
                            .withDetail("onlineBridgeCount", registry.authenticatedSessions().size());
                }
            } else {
                builder.withDetail("baseUrl", properties.baseUrl())
                        .withDetail("endpoint", properties.endpoint().models());
            }
            return builder.build();
        } catch (OpenClawException ex) {
            Health.Builder builder = Health.down()
                    .withDetail("transport", transport)
                    .withDetail("upstreamStatus", ex.getStatus())
                    .withDetail("error", ex.getMessage());
            if ("relay".equals(transport)) {
                BridgeSessionRegistry registry = bridgeSessionRegistry.getIfAvailable();
                if (registry != null) {
                    builder.withDetail("onlineBridgeCount", registry.authenticatedSessions().size());
                }
            } else {
                builder.withDetail("baseUrl", properties.baseUrl());
            }
            return builder.build();
        } catch (Exception ex) {
            log.warn("OpenClaw health check failed: {}", ex.getMessage());
            return Health.down(ex)
                    .withDetail("transport", transport)
                    .withDetail("baseUrl", properties.baseUrl())
                    .build();
        }
    }

    private String resolveTransport() {
        if (StringUtils.hasText(properties.transport())) {
            return properties.transport().trim().toLowerCase();
        }
        return "http";
    }
}
