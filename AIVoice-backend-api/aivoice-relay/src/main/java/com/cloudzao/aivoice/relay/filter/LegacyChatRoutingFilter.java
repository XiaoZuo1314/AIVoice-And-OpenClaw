package com.cloudzao.aivoice.relay.filter;

import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.relay.config.RelayProperties;
import com.cloudzao.aivoice.relay.session.BridgeSession;
import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import com.cloudzao.aivoice.user.config.UserAuthProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collection;

/**
 * 内测 legacy：关闭 Chat API Key 鉴权时，将聊天请求路由到当前在线的 Bridge。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "openclaw.transport", havingValue = "relay")
@ConditionalOnProperty(prefix = "aivoice.user", name = "chat-auth-enabled", havingValue = "false", matchIfMissing = true)
public class LegacyChatRoutingFilter extends OncePerRequestFilter {

    private final BridgeSessionRegistry sessionRegistry;
    private final RelayProperties relayProperties;
    private final UserAuthProperties userAuthProperties;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/agents/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            bindRoutingContext();
            filterChain.doFilter(request, response);
        } finally {
            BridgeRoutingContext.clear();
        }
    }

    private void bindRoutingContext() {
        Collection<BridgeSession> online = sessionRegistry.authenticatedSessions();
        if (!online.isEmpty()) {
            BridgeSession session = online.iterator().next();
            BridgeRoutingContext.set(session.getUserId(), session.getBridgeId());
            return;
        }

        String configuredDefault = userAuthProperties.legacyDefaultBridgeId();
        if (StringUtils.hasText(configuredDefault)) {
            sessionRegistry.getByBridgeId(configuredDefault).ifPresent(session ->
                    BridgeRoutingContext.set(session.getUserId(), session.getBridgeId()));
            return;
        }

        String relayDefault = relayProperties.defaultBridgeId();
        if (StringUtils.hasText(relayDefault)) {
            sessionRegistry.getByBridgeId(relayDefault).ifPresent(session ->
                    BridgeRoutingContext.set(session.getUserId(), session.getBridgeId()));
        }
    }
}
