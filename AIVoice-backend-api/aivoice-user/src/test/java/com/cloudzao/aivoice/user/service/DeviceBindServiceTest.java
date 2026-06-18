package com.cloudzao.aivoice.user.service;

import com.cloudzao.aivoice.user.entity.AivoiceUser;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
import com.cloudzao.aivoice.user.mapper.BridgeDeviceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceBindServiceTest {

    private static final String MAC = "AA:BB:CC:DD:EE:FF";
    private static final String DEVICE_ID = "SN-AABBCCDDEEFF";
    private static final String OPENID = "o-test-openid";
    private static final String UNIONID = "u-test-unionid";

    @Mock
    private AivoiceUserService userService;

    @Mock
    private ApiKeyService apiKeyService;

    @Mock
    private BridgeDeviceMapper deviceMapper;

    @Mock
    private BridgeInstallCommandBuilder installCommandBuilder;

    @InjectMocks
    private DeviceBindService deviceBindService;

    private AivoiceUser user;

    @BeforeEach
    void setUp() {
        user = AivoiceUser.forWeChatUser(OPENID, UNIONID);
    }

    @Test
    void bindAndProvision_firstBind_issuesKeyAndInstallCommands() {
        when(userService.findOrCreateByOpenId(OPENID, UNIONID)).thenReturn(user);
        when(deviceMapper.selectOne(any())).thenReturn(null);
        when(apiKeyService.hasActiveKey(DEVICE_ID)).thenReturn(false);
        ApiKeyService.CreatedApiKey created = new ApiKeyService.CreatedApiKey(
                user.getId(), "ock_testkey", "ock_test", LocalDateTime.now());
        when(apiKeyService.issueKeyForBoundDevice(user.getId(), DEVICE_ID)).thenReturn(created);
        when(installCommandBuilder.linuxCommand("ock_testkey", DEVICE_ID)).thenReturn("linux-cmd");
        when(installCommandBuilder.windowsCommand("ock_testkey", DEVICE_ID)).thenReturn("win-cmd");

        DeviceBindResult result = deviceBindService.bindAndProvision(OPENID, UNIONID, MAC);

        assertThat(result.deviceId()).isEqualTo(DEVICE_ID);
        assertThat(result.mac()).isEqualTo("AA:BB:CC:DD:EE:FF");
        assertThat(result.apiKey()).isEqualTo("ock_testkey");
        assertThat(result.hasActiveKey()).isTrue();
        assertThat(result.installCommandLinux()).isEqualTo("linux-cmd");
        verify(deviceMapper).insert(any(BridgeDevice.class));
    }

    @Test
    void bindAndProvision_existingActiveKey_doesNotRotate() {
        when(userService.findOrCreateByOpenId(OPENID, UNIONID)).thenReturn(user);
        BridgeDevice existing = BridgeDevice.forWeChatBoundDevice(user.getId(), DEVICE_ID, MAC);
        when(deviceMapper.selectOne(any())).thenReturn(existing);
        when(apiKeyService.hasActiveKey(DEVICE_ID)).thenReturn(true);
        when(apiKeyService.findActiveKeyPrefix(DEVICE_ID)).thenReturn(Optional.of("ock_abcd"));

        DeviceBindResult result = deviceBindService.bindAndProvision(OPENID, UNIONID, MAC);

        assertThat(result.apiKey()).isNull();
        assertThat(result.keyPrefix()).isEqualTo("ock_abcd");
        assertThat(result.hasActiveKey()).isTrue();
        assertThat(result.installCommandLinux()).isNull();
        verify(apiKeyService, never()).issueKeyForBoundDevice(any(), any());
    }

    @Test
    void bindAndProvision_deviceOwnedByOtherUser_throws() {
        when(userService.findOrCreateByOpenId(OPENID, UNIONID)).thenReturn(user);
        UUID otherUser = UUID.randomUUID();
        BridgeDevice existing = BridgeDevice.forWeChatBoundDevice(otherUser, DEVICE_ID, MAC);
        when(deviceMapper.selectOne(any())).thenReturn(existing);

        assertThatThrownBy(() -> deviceBindService.bindAndProvision(OPENID, UNIONID, MAC))
                .isInstanceOf(DeviceBindException.class)
                .extracting(e -> ((DeviceBindException) e).getCode())
                .isEqualTo("DEVICE_ALREADY_BOUND");
    }

    @Test
    void resetKey_rotatesKeyAndReturnsInstallCommands() {
        when(userService.findOrCreateByOpenId(OPENID, UNIONID)).thenReturn(user);
        BridgeDevice existing = BridgeDevice.forWeChatBoundDevice(user.getId(), DEVICE_ID, MAC);
        when(deviceMapper.selectOne(any())).thenReturn(existing);
        ApiKeyService.CreatedApiKey created = new ApiKeyService.CreatedApiKey(
                user.getId(), "ock_newkey", "ock_new", LocalDateTime.now());
        when(apiKeyService.resetKeyByDevice(DEVICE_ID)).thenReturn(created);
        when(installCommandBuilder.linuxCommand("ock_newkey", DEVICE_ID)).thenReturn("linux-cmd");
        when(installCommandBuilder.windowsCommand("ock_newkey", DEVICE_ID)).thenReturn("win-cmd");

        DeviceBindResult result = deviceBindService.resetKey(OPENID, UNIONID, MAC);

        assertThat(result.apiKey()).isEqualTo("ock_newkey");
        assertThat(result.installCommandLinux()).isEqualTo("linux-cmd");
    }
}
