package com.cloudzao.aivoice.agent.controller.dto;

import java.util.UUID;

public record CreateConversationRequest(
        String title,
        String model,
        String systemPrompt
) {
}
