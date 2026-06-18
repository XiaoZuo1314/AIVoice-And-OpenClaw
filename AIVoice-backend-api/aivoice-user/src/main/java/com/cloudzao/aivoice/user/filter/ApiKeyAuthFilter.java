package com.cloudzao.aivoice.user.filter;

import com.cloudzao.aivoice.common.context.BridgeRoutingContext;
import com.cloudzao.aivoice.common.web.ApiResponse;
import com.cloudzao.aivoice.common.web.ApiResponseWriter;
import com.cloudzao.aivoice.user.config.UserAuthProperties;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
import com.cloudzao.aivoice.user.service.BridgeAuthService;
import com.cloudzao.aivoice.user.service.BridgeDeviceService;
import com.cloudzao.aivoice.user.service.DeviceOnlineChecker;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "aivoice.user", name = "chat-auth-enabled", havingValue = "true")
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    private static final String HEADER_DEVICE_ID = "X-Device-Id";

    private final BridgeDeviceService bridgeDeviceService;
    private final UserAuthProperties authProperties;
    private final ApiResponseWriter apiResponseWriter;
    private final ObjectProvider<DeviceOnlineChecker> deviceOnlineChecker;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !(path.startsWith("/api/v1/agents/") || path.startsWith("/api/v1/conversations"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            if (!authProperties.isChatAuthEnabled()) {
                String deviceId = authProperties.legacyDefaultBridgeId();
                if (StringUtils.hasText(deviceId)) {
                    BridgeRoutingContext.set(BridgeAuthService.LEGACY_USER_ID, deviceId);
                }
                filterChain.doFilter(request, response);
                return;
            }

            String deviceId = request.getHeader(HEADER_DEVICE_ID);
            if (!StringUtils.hasText(deviceId)) {
                writeApiResponse(response, HttpStatus.BAD_REQUEST, "请求头 X-Device-Id 必填");
                return;
            }
            deviceId = deviceId.trim();

            BridgeDevice device = bridgeDeviceService.findActiveByDeviceId(deviceId).orElse(null);
            if (device == null) {
                writeApiResponse(response, HttpStatus.FORBIDDEN, "设备不存在或未激活");
                return;
            }

            DeviceOnlineChecker onlineChecker = deviceOnlineChecker.getIfAvailable();
            if (onlineChecker != null && !onlineChecker.isDeviceOnline(deviceId)) {
                writeApiResponse(response, HttpStatus.SERVICE_UNAVAILABLE,
                        "设备 Bridge 未连接，请确认 Bridge 已启动并完成 hello");
                return;
            }

            BridgeRoutingContext.set(device.getUserId(), deviceId);
            filterChain.doFilter(request, response);
        } finally {
            BridgeRoutingContext.clear();
        }
    }

    private void writeApiResponse(HttpServletResponse response, HttpStatus status, String message)
            throws IOException {
        apiResponseWriter.write(response, status, ApiResponse.fail(status.value(), message));
    }
}
