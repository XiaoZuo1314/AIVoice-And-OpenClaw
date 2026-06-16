package com.cloudzao.aivoice.bridge.client;

import com.cloudzao.aivoice.bridge.config.BridgeProperties;
import com.cloudzao.aivoice.bridge.handler.BridgeTaskHandler;
import com.cloudzao.aivoice.relay.protocol.BridgeHelloOkPayload;
import com.cloudzao.aivoice.relay.protocol.BridgeHelloPayload;
import com.cloudzao.aivoice.relay.protocol.BridgeHelloRejectPayload;
import com.cloudzao.aivoice.relay.protocol.BridgeMessage;
import com.cloudzao.aivoice.relay.protocol.BridgeMessageType;
import com.cloudzao.aivoice.relay.protocol.RelayMessageCodec;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.WebSocketClient;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 管理 Bridge 到 Relay 的出站 WebSocket 连接与自动重连。
 */
@Slf4j
public class BridgeConnectionManager {

    private final BridgeProperties properties;
    private final BridgeTaskHandler taskHandler;
    private final RelayMessageCodec codec;
    private final WebSocketClient webSocketClient = new StandardWebSocketClient();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "bridge-connection");
        t.setDaemon(false);
        return t;
    });
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicLong backoffMs = new AtomicLong();
    private volatile WebSocketSession session;
    private volatile boolean helloOk = false;
    private volatile ScheduledFuture<?> heartbeatFuture;

    public BridgeConnectionManager(
            BridgeProperties properties,
            BridgeTaskHandler taskHandler,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.taskHandler = taskHandler;
        this.codec = new RelayMessageCodec(objectMapper);
        this.backoffMs.set(properties.reconnectMin().toMillis());
    }

    @PostConstruct
    void start() {
        scheduler.submit(this::connectLoop);
    }

    @PreDestroy
    void stop() {
        running.set(false);
        stopHeartbeat();
        scheduler.shutdownNow();
        closeSession();
    }

    private void connectLoop() {
        while (running.get()) {
            try {
                if (session == null || !session.isOpen()) {
                    connectOnce();
                }
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("Bridge connect failed, will retry: {}", e.getMessage());
                closeSession();
                try {
                    sleepBackoff();
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void sleepBackoff() throws InterruptedException {
        long delay = backoffMs.get();
        backoffMs.set(Math.min(delay * 2, properties.reconnectMax().toMillis()));
        Thread.sleep(delay);
    }

    private void connectOnce() throws Exception {
        helloOk = false;
        BridgeClientHandler handler = new BridgeClientHandler();
        session = webSocketClient.execute(handler, null, URI.create(properties.relayUrl())).get(30, TimeUnit.SECONDS);
        backoffMs.set(properties.reconnectMin().toMillis());
        log.info("Bridge websocket session established to {}", properties.relayUrl());
    }

    private void markDisconnected() {
        helloOk = false;
        stopHeartbeat();
        closeSession();
    }

    private void startHeartbeat(int intervalSec) {
        stopHeartbeat();
        if (intervalSec <= 0) {
            intervalSec = 30;
        }
        heartbeatFuture = scheduler.scheduleAtFixedRate(() -> {
            try {
                if (!helloOk || session == null || !session.isOpen()) {
                    return;
                }
                sendOutbound(codec.encode(BridgeMessage.of(BridgeMessageType.PING, codec.toJsonNode(null))));
            } catch (Exception e) {
                log.warn("Bridge heartbeat ping failed: {}", e.getMessage());
            }
        }, intervalSec, intervalSec, TimeUnit.SECONDS);
    }

    private void stopHeartbeat() {
        if (heartbeatFuture != null) {
            heartbeatFuture.cancel(false);
            heartbeatFuture = null;
        }
    }

    private void closeSession() {
        try {
            if (session != null && session.isOpen()) {
                session.close();
            }
        } catch (Exception ignored) {
            // best effort
        }
        session = null;
        helloOk = false;
    }

    private void sendHello(WebSocketSession webSocketSession) throws Exception {
        BridgeHelloPayload payload = new BridgeHelloPayload(
                properties.deviceId(),
                properties.bridgeToken(),
                properties.platform(),
                properties.bridgeVersion(),
                properties.localGatewayUrl(),
                List.of("chat", "chat.stream", "models"));
        BridgeMessage hello = BridgeMessage.of(BridgeMessageType.BRIDGE_HELLO, codec.toJsonNode(payload));
        webSocketSession.sendMessage(new TextMessage(codec.encode(hello)));
    }

    private void sendOutbound(String text) {
        try {
            if (session != null && session.isOpen()) {
                session.sendMessage(new TextMessage(text));
            }
        } catch (Exception e) {
            log.warn("Failed to send bridge outbound message: {}", e.getMessage());
        }
    }

    private final class BridgeClientHandler extends TextWebSocketHandler {

        @Override
        public void afterConnectionEstablished(WebSocketSession webSocketSession) throws Exception {
            session = webSocketSession;
            sendHello(webSocketSession);
        }

        @Override
        protected void handleTextMessage(WebSocketSession webSocketSession, TextMessage message) {
            BridgeMessage bridgeMessage = codec.decode(message.getPayload());
            BridgeMessageType type = bridgeMessage.messageType();
            if (type == BridgeMessageType.BRIDGE_HELLO_OK) {
                BridgeHelloOkPayload ok = codec.payloadAs(bridgeMessage, BridgeHelloOkPayload.class);
                helloOk = true;
                log.info("Bridge hello ok: relaySessionId={}, heartbeatIntervalSec={}",
                        ok.sessionId(), ok.heartbeatIntervalSec());
                startHeartbeat(ok.heartbeatIntervalSec());
                return;
            }
            if (type == BridgeMessageType.BRIDGE_HELLO_REJECT) {
                BridgeHelloRejectPayload reject = codec.payloadAs(bridgeMessage, BridgeHelloRejectPayload.class);
                log.error("Bridge hello rejected: {}", reject.reason());
                markDisconnected();
                return;
            }
            if (!helloOk) {
                return;
            }
            if (type == BridgeMessageType.PING) {
                sendOutbound(codec.encode(BridgeMessage.of(BridgeMessageType.PONG, codec.toJsonNode(null))));
                return;
            }
            if (type == BridgeMessageType.PONG) {
                return;
            }
            taskHandler.handleMessage(webSocketSession, codec, bridgeMessage, BridgeConnectionManager.this::sendOutbound);
        }

        @Override
        public void afterConnectionClosed(WebSocketSession webSocketSession, CloseStatus status) {
            log.warn("Bridge websocket closed: {}", status);
            markDisconnected();
        }
    }
}
