package com.cloudzao.aivoice.relay.session;

import lombok.Getter;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * 已认证的 Bridge WebSocket 会话。
 */
@Getter
public class BridgeSession {

    private final String sessionId;
    private final String bridgeId;
    private final UUID userId;
    private final WebSocketSession webSocketSession;
    private volatile Instant lastPongAt;
    private volatile boolean authenticated;

    public BridgeSession(String bridgeId, UUID userId, WebSocketSession webSocketSession) {
        this.sessionId = UUID.randomUUID().toString();
        this.bridgeId = bridgeId;
        this.userId = userId;
        this.webSocketSession = webSocketSession;
        this.lastPongAt = Instant.now();
        this.authenticated = false;
    }

    public void markAuthenticated() {
        this.authenticated = true;
        this.lastPongAt = Instant.now();
    }

    public void touchPong() {
        this.lastPongAt = Instant.now();
    }

    public boolean isOpen() {
        return webSocketSession.isOpen();
    }

    public void sendText(String text) throws IOException {
        webSocketSession.sendMessage(new TextMessage(text));
    }
}
