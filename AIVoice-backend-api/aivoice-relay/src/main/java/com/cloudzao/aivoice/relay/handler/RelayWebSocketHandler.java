package com.cloudzao.aivoice.relay.handler;

import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.protocol.BridgeHelloOkPayload;
import com.cloudzao.aivoice.relay.protocol.BridgeHelloPayload;
import com.cloudzao.aivoice.relay.protocol.BridgeHelloRejectPayload;
import com.cloudzao.aivoice.relay.protocol.BridgeMessage;
import com.cloudzao.aivoice.relay.protocol.BridgeMessageType;
import com.cloudzao.aivoice.relay.protocol.RelayMessageCodec;
import com.cloudzao.aivoice.relay.service.RelayTaskDispatcher;
import com.cloudzao.aivoice.relay.session.BridgeSession;
import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import com.cloudzao.aivoice.user.service.BridgeAuthService;
import com.cloudzao.aivoice.user.service.HelloAuthResult;
import com.cloudzao.aivoice.user.service.HelloAuthStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Relay WebSocket 服务端：Bridge 连接、鉴权与消息路由。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "aivoice.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RelayWebSocketHandler extends TextWebSocketHandler {

    private final RelayProperties properties;
    private final BridgeSessionRegistry sessionRegistry;
    private final RelayMessageCodec codec;
    private final RelayTaskDispatcher taskDispatcher;
    private final BridgeAuthService bridgeAuthService;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        log.info("Bridge websocket connected: sessionId={}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        BridgeMessage bridgeMessage = codec.decode(message.getPayload());
        BridgeMessageType type = bridgeMessage.messageType();

        if (type == BridgeMessageType.BRIDGE_HELLO) {
            handleHello(session, bridgeMessage);
            return;
        }

        BridgeSession bridgeSession = sessionRegistry.getByBridgeId(resolveBridgeId(session))
                .filter(s -> s.getWebSocketSession().getId().equals(session.getId()))
                .orElse(null);
        if (bridgeSession == null || !bridgeSession.isAuthenticated()) {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("HELLO_REQUIRED"));
            return;
        }

        if (type == BridgeMessageType.PING) {
            BridgeMessage pong = BridgeMessage.of(BridgeMessageType.PONG, codec.toJsonNode(null));
            bridgeSession.sendText(codec.encode(pong));
            return;
        }

        if (type == BridgeMessageType.PONG) {
            bridgeSession.touchPong();
            return;
        }

        taskDispatcher.handleBridgeMessage(bridgeSession, bridgeMessage);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String bridgeId = (String) session.getAttributes().get("bridgeId");
        if (bridgeId != null) {
            sessionRegistry.getByBridgeId(bridgeId)
                    .filter(s -> s.getWebSocketSession().getId().equals(session.getId()))
                    .ifPresent(sessionRegistry::unregister);
            log.info("Bridge websocket closed: bridgeId={}, status={}", bridgeId, status);
        }
    }

    private void handleHello(WebSocketSession session, BridgeMessage message) throws Exception {
        BridgeHelloPayload hello = codec.payloadAs(message, BridgeHelloPayload.class);
        if (!StringUtils.hasText(hello.bridgeId())) {
            reject(session, "DEVICE_ID_REQUIRED");
            return;
        }

        HelloAuthResult auth = bridgeAuthService.authenticateHello(hello.token(), hello.bridgeId());
        if (!auth.isOk()) {
            reject(session, mapAuthReason(auth.status()));
            return;
        }

        BridgeSession bridgeSession = new BridgeSession(hello.bridgeId(), auth.userId(), session);
        bridgeSession.markAuthenticated();
        session.getAttributes().put("bridgeId", hello.bridgeId());
        sessionRegistry.register(bridgeSession);

        BridgeHelloOkPayload okPayload = new BridgeHelloOkPayload(
                bridgeSession.getSessionId(),
                System.currentTimeMillis(),
                (int) properties.heartbeatInterval().getSeconds(),
                (int) properties.streamTimeout().getSeconds());
        BridgeMessage ok = BridgeMessage.of(BridgeMessageType.BRIDGE_HELLO_OK, codec.toJsonNode(okPayload));
        bridgeSession.sendText(codec.encode(ok));
        log.info("Bridge hello ok: deviceId={}, userId={}, sessionId={}",
                hello.bridgeId(), auth.userId(), bridgeSession.getSessionId());
    }

    private String mapAuthReason(HelloAuthStatus status) {
        if (status == HelloAuthStatus.INVALID_DEVICE_ID) {
            return "INVALID_DEVICE_ID";
        }
        if (status == HelloAuthStatus.DEVICE_BOUND_TO_OTHER_USER) {
            return "DEVICE_BOUND_TO_OTHER_USER";
        }
        return "INVALID_TOKEN";
    }

    private void reject(WebSocketSession session, String reason) throws Exception {
        BridgeHelloRejectPayload payload = new BridgeHelloRejectPayload(reason);
        BridgeMessage reject = BridgeMessage.of(BridgeMessageType.BRIDGE_HELLO_REJECT, codec.toJsonNode(payload));
        session.sendMessage(new TextMessage(codec.encode(reject)));
        session.close(CloseStatus.POLICY_VIOLATION.withReason(reason));
    }

    private String resolveBridgeId(WebSocketSession session) {
        Object bridgeId = session.getAttributes().get("bridgeId");
        return bridgeId != null ? bridgeId.toString() : "";
    }
}
