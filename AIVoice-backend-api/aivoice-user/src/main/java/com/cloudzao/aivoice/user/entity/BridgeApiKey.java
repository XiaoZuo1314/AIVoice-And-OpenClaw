package com.cloudzao.aivoice.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cloudzao.aivoice.user.domain.ApiKeyStatus;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@TableName("bridge_api_key")
@Getter
@Setter
@NoArgsConstructor
public class BridgeApiKey {

    @TableId(type = IdType.INPUT)
    private UUID id;

    private UUID userId;

    /**
     * v1.8 起 key 升级为 device 级凭证（方案 C）：每条 key 必须明确归属一个 device。
     * 同一 device 同时只允许一把 active key（由 DB partial unique index + service 兜底）。
     */
    private String deviceId;

    private String keyHash;

    private String keyPrefix;

    private ApiKeyStatus status;

    private LocalDateTime createdAt;

    private LocalDateTime revokedAt;

    public BridgeApiKey(UUID userId, String deviceId, String keyHash, String keyPrefix) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.deviceId = deviceId;
        this.keyHash = keyHash;
        this.keyPrefix = keyPrefix;
        this.status = ApiKeyStatus.active;
        this.createdAt = LocalDateTime.now();
    }
}
