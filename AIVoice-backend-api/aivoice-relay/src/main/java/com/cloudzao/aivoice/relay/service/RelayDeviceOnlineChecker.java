package com.cloudzao.aivoice.relay.service;

import com.cloudzao.aivoice.relay.session.BridgeSessionRegistry;
import com.cloudzao.aivoice.user.service.DeviceOnlineChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "aivoice.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RelayDeviceOnlineChecker implements DeviceOnlineChecker {

    private final BridgeSessionRegistry sessionRegistry;

    @Override
    public boolean isDeviceOnline(String deviceId) {
        return sessionRegistry.hasAuthenticatedBridge(deviceId);
    }
}
