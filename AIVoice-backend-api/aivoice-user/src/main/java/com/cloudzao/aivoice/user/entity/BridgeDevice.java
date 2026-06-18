package com.cloudzao.aivoice.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cloudzao.aivoice.user.domain.DeviceStatus;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@TableName("bridge_device")
@Getter
@Setter
@NoArgsConstructor
public class BridgeDevice {

    @TableId(type = IdType.INPUT)
    private UUID id;

    private UUID userId;

    private String bridgeId;

    private String mac;

    private String deviceId;

    private DeviceStatus status;

    private LocalDateTime lastSeenAt;

    private LocalDateTime createdAt;

    public BridgeDevice(UUID userId, String bridgeId, String mac) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.bridgeId = bridgeId;
        this.mac = mac;
        this.status = DeviceStatus.active;
        this.lastSeenAt = LocalDateTime.now();
        this.createdAt = LocalDateTime.now();
    }

    public static BridgeDevice forProvisionedDevice(UUID userId, String deviceId) {
        BridgeDevice d = new BridgeDevice();
        d.id = UUID.randomUUID();
        d.userId = userId;
        d.deviceId = deviceId;
        d.status = DeviceStatus.active;
        d.lastSeenAt = LocalDateTime.now();
        d.createdAt = LocalDateTime.now();
        return d;
    }

    public static BridgeDevice forWeChatBoundDevice(UUID userId, String deviceId, String mac) {
        BridgeDevice d = forProvisionedDevice(userId, deviceId);
        d.mac = mac;
        return d;
    }
}
