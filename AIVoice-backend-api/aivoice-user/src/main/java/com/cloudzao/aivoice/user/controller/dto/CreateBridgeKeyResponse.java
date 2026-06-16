package com.cloudzao.aivoice.user.controller.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record CreateBridgeKeyResponse(
        UUID userId,
        String apiKey,
        String keyPrefix,
        LocalDateTime createdAt
) {
}
