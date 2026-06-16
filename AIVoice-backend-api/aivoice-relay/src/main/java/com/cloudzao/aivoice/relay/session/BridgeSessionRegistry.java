package com.cloudzao.aivoice.relay.session;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bridge 会话注册表；同 bridgeId 新连接顶替旧连接。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "aivoice.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BridgeSessionRegistry {

    private final Map<String, BridgeSession> byBridgeId = new ConcurrentHashMap<>();
    private final Map<String, String> sessionIdToBridgeId = new ConcurrentHashMap<>();

    public void register(BridgeSession session) {
        BridgeSession previous = byBridgeId.put(session.getBridgeId(), session);
        sessionIdToBridgeId.put(session.getSessionId(), session.getBridgeId());
        if (previous != null && previous.getWebSocketSession() != session.getWebSocketSession()) {
            log.info("Replacing previous bridge session for bridgeId={}", session.getBridgeId());
            closeQuietly(previous);
        }
    }

    public void unregister(BridgeSession session) {
        byBridgeId.computeIfPresent(session.getBridgeId(), (id, current) ->
                current.getSessionId().equals(session.getSessionId()) ? null : current);
        sessionIdToBridgeId.remove(session.getSessionId());
    }

    public Optional<BridgeSession> getByBridgeId(String bridgeId) {
        BridgeSession session = byBridgeId.get(bridgeId);
        if (session != null && session.isOpen() && session.isAuthenticated()) {
            return Optional.of(session);
        }
        return Optional.empty();
    }

    public Optional<BridgeSession> getDefault(String defaultBridgeId) {
        return getByBridgeId(defaultBridgeId);
    }

    public boolean hasAuthenticatedBridge(String bridgeId) {
        return getByBridgeId(bridgeId).isPresent();
    }

    public Collection<BridgeSession> authenticatedSessions() {
        return byBridgeId.values().stream()
                .filter(s -> s.isAuthenticated() && s.isOpen())
                .toList();
    }

    private void closeQuietly(BridgeSession session) {
        try {
            if (session.getWebSocketSession().isOpen()) {
                session.getWebSocketSession().close();
            }
        } catch (Exception ignored) {
            // best effort
        }
    }
}
