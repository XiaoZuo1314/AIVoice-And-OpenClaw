package com.cloudzao.aivoice.agent.service;

import com.cloudzao.aivoice.common.config.ChatProperties;
import com.cloudzao.aivoice.user.service.ConversationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 会话标题异步生成（v1.8，默认关闭）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationTitleService {

    private final ChatProperties chatProperties;
    private final ConversationService conversationService;

    @Async
    public void maybeGenerateTitle(UUID userId, UUID conversationId, String userMessage, String assistantReply) {
        if (!chatProperties.title().enabled()) {
            return;
        }
        try {
            String title = summarizeTitle(userMessage, assistantReply);
            if (title != null && !title.isBlank()) {
                conversationService.update(userId, conversationId, title, null, null, null, null);
            }
        } catch (Exception e) {
            log.warn("Failed to generate conversation title for {}: {}", conversationId, e.getMessage());
        }
    }

    private String summarizeTitle(String userMessage, String assistantReply) {
        String source = (userMessage != null ? userMessage : "").trim();
        if (source.isBlank()) {
            source = (assistantReply != null ? assistantReply : "").trim();
        }
        if (source.isBlank()) {
            return "新对话";
        }
        return source.length() > 20 ? source.substring(0, 20) : source;
    }
}
