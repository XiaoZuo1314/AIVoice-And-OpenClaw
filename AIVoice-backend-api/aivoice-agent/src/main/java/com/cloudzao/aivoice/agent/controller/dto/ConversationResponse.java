package com.cloudzao.aivoice.agent.controller.dto;

import com.cloudzao.aivoice.user.domain.ConversationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.UUID;

public record ConversationResponse(
        UUID id,
        String deviceId,
        String title,
        String model,
        String systemPrompt,
        ConversationStatus status,
        LocalDateTime lastMessageAt,
        Integer version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,

        @Schema(description = "OpenClaw session 路由键（调试用）", example = "aivoice:conv:550e8400-e29b-41d4-a716-446655440000")
        String openclawSessionKey
) {
}
