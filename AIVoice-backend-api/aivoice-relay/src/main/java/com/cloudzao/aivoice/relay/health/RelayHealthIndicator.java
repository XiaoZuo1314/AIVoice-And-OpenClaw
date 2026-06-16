package com.cloudzao.aivoice.relay.health;

import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.session.BridgeSession;
import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Relay Bridge 连接健康指示器。
 */
@Component("relay")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "aivoice.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RelayHealthIndicator implements HealthIndicator {

    private final BridgeSessionRegistry sessionRegistry;
    private final RelayProperties properties;

    @Override
    public Health health() {
        var sessions = sessionRegistry.authenticatedSessions();
        if (sessions.isEmpty()) {
            return Health.down()
                    .withDetail("bridgeConnected", false)
                    .withDetail("onlineBridgeCount", 0)
                    .withDetail("error", "BRIDGE_OFFLINE")
                    .build();
        }
        BridgeSession session = sessions.iterator().next();
        return Health.up()
                .withDetail("bridgeConnected", true)
                .withDetail("onlineBridgeCount", sessions.size())
                .withDetail("bridgeId", session.getBridgeId())
                .withDetail("sessionId", session.getSessionId())
                .withDetail("lastPongAt", session.getLastPongAt().toString())
                .build();
    }
}
