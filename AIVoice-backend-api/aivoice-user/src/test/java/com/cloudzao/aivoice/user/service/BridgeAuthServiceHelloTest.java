package com.cloudzao.aivoice.user.service;

import com.cloudzao.aivoice.user.config.UserAuthProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BridgeAuthServiceHelloTest {

    @Mock
    private ApiKeyService apiKeyService;

    @Mock
    private BridgeDeviceService bridgeDeviceService;

    @Mock
    private UserAuthProperties authProperties;

    @InjectMocks
    private BridgeAuthService bridgeAuthService;

    @BeforeEach
    void setUp() {
        when(authProperties.isRelayLegacyMode()).thenReturn(false);
    }

    @Test
    void authenticateHello_ok_whenTokenAndDeviceMatch() {
        UUID userId = UUID.randomUUID();
        when(apiKeyService.resolveUserIdByDevice("token-1", "device-1")).thenReturn(Optional.of(userId));

        HelloAuthResult result = bridgeAuthService.authenticateHello("token-1", "device-1");

        assertThat(result.status()).isEqualTo(HelloAuthStatus.OK);
        assertThat(result.userId()).isEqualTo(userId);
        verify(bridgeDeviceService).touchLastSeen("device-1");
    }

    @Test
    void authenticateHello_invalidToken_whenDeviceMismatch() {
        when(apiKeyService.resolveUserIdByDevice("token-1", "other-device")).thenReturn(Optional.empty());

        HelloAuthResult result = bridgeAuthService.authenticateHello("token-1", "other-device");

        assertThat(result.status()).isEqualTo(HelloAuthStatus.INVALID_TOKEN);
    }
}
