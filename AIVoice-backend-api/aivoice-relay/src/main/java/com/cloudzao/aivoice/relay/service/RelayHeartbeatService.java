package com.cloudzao.aivoice.relay.service;

import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.protocol.BridgeMessage;
import com.cloudzao.aivoice.relay.protocol.BridgeMessageType;
import com.cloudzao.aivoice.relay.protocol.RelayMessageCodec;
import com.cloudzao.aivoice.relay.session.BridgeSession;
import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 定期向 Bridge 发送 ping，避免空闲 WebSocket 被中间网络断开；超时未 pong 则关闭会话。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "aivoice.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RelayHeartbeatService {

    private final RelayProperties properties;
    private final BridgeSessionRegistry sessionRegistry;
    private final RelayMessageCodec codec;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "relay-heartbeat");
        t.setDaemon(false);
        return t;
    });

    @PostConstruct
    void start() {
        long intervalMs = properties.heartbeatInterval().toMillis();
        scheduler.scheduleAtFixedRate(this::heartbeat, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
        log.info("Relay heartbeat started: interval={}", properties.heartbeatInterval());
    }

    @PreDestroy
    void stop() {
        scheduler.shutdownNow();
    }

    private void heartbeat() {
        Duration staleThreshold = properties.heartbeatInterval().multipliedBy(2);
        Instant now = Instant.now();
        String pingJson = codec.encode(BridgeMessage.of(BridgeMessageType.PING, codec.toJsonNode(null)));

        for (BridgeSession session : sessionRegistry.authenticatedSessions()) {
            if (now.minus(staleThreshold).isAfter(session.getLastPongAt())) {
                log.warn("Bridge heartbeat stale, closing: bridgeId={}, lastPongAt={}",
                        session.getBridgeId(), session.getLastPongAt());
                closeQuietly(session);
                sessionRegistry.unregister(session);
                continue;
            }
            try {
                session.sendText(pingJson);
            } catch (Exception e) {
                log.warn("Failed to ping bridgeId={}: {}", session.getBridgeId(), e.getMessage());
                closeQuietly(session);
                sessionRegistry.unregister(session);
            }
        }
    }

    private void closeQuietly(BridgeSession session) {
        try {
            if (session.getWebSocketSession().isOpen()) {
                session.getWebSocketSession().close(CloseStatus.GOING_AWAY.withReason("HEARTBEAT_STALE"));
            }
        } catch (Exception ignored) {
            // best effort
        }
    }
}
