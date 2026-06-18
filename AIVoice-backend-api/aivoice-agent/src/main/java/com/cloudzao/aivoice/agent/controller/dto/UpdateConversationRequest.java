package com.cloudzao.aivoice.agent.controller.dto;

import com.cloudzao.aivoice.user.domain.ConversationStatus;

public record UpdateConversationRequest(
        String title,
        String model,
        String systemPrompt,
        ConversationStatus status,
        Integer expectedVersion
) {
}
