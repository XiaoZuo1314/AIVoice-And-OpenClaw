package com.cloudzao.aivoice.user.controller.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record ProvisionDeviceResponse(
        UUID userId,
        String deviceId,
        String apiKey,
        String keyPrefix,
        LocalDateTime createdAt
) {
}
