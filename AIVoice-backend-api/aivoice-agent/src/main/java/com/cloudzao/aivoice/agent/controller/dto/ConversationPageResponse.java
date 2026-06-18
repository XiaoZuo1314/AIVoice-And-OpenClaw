package com.cloudzao.aivoice.agent.controller.dto;

import java.util.List;

public record ConversationPageResponse(
        List<ConversationResponse> records,
        int page,
        int size,
        long total
) {
}
