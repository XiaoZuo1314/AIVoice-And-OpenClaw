package com.cloudzao.aivoice.user.service;

import com.cloudzao.aivoice.user.domain.DeviceStatus;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
import com.cloudzao.aivoice.user.mapper.BridgeDeviceMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BridgeDeviceServiceTest {

    @Mock
    private BridgeDeviceMapper deviceMapper;

    @InjectMocks
    private BridgeDeviceService bridgeDeviceService;

    @Test
    void findActiveByDeviceId_returnsRowWhenActive() {
        BridgeDevice device = BridgeDevice.forProvisionedDevice(UUID.randomUUID(), "SN-001");
        when(deviceMapper.selectOne(any())).thenReturn(device);

        assertThat(bridgeDeviceService.findActiveByDeviceId("SN-001")).contains(device);
    }

    @Test
    void bindOnHello_updatesExistingProvisionRow() {
        UUID userId = UUID.randomUUID();
        BridgeDevice device = BridgeDevice.forProvisionedDevice(userId, "SN-001");
        when(deviceMapper.selectOne(any())).thenReturn(device);

        bridgeDeviceService.bindOnHello(userId, "SN-001");

        verify(deviceMapper).updateById(device);
        assertThat(device.getStatus()).isEqualTo(DeviceStatus.active);
    }

    @Test
    void bindOnHello_rejectsWhenDeviceMissing() {
        when(deviceMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> bridgeDeviceService.bindOnHello(UUID.randomUUID(), "SN-404"))
                .isInstanceOf(BridgeDeviceService.DeviceBindingException.class)
                .hasMessage("DEVICE_NOT_FOUND");
    }
}
