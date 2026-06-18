package com.cloudzao.aivoice.conversation;

import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.user.domain.MessageStatus;
import com.cloudzao.aivoice.user.entity.AivoiceChatTurn;
import com.cloudzao.aivoice.user.entity.AivoiceConversation;
import com.cloudzao.aivoice.user.entity.AivoiceUser;
import com.cloudzao.aivoice.user.mapper.AivoiceChatTurnMapper;
import com.cloudzao.aivoice.user.mapper.AivoiceUserMapper;
import com.cloudzao.aivoice.user.service.ChatTurnService;
import com.cloudzao.aivoice.user.service.ConversationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ChatConversationIntegrationTest {

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private ChatTurnService chatTurnService;

    @Autowired
    private AivoiceChatTurnMapper turnMapper;

    @Autowired
    private AivoiceUserMapper userMapper;

    @Test
    void chatTurn_persistsUsageWithoutContent() {
        AivoiceUser user = new AivoiceUser("test-user");
        userMapper.insert(user);
        UUID userId = user.getId();
        AivoiceConversation conversation = conversationService.create(userId, "device-1", null, null, null);

        assertThat(conversation.getOpenclawSessionKey()).startsWith("aivoice:conv:");

        AivoiceChatTurn turn = chatTurnService.createPlaceholder(conversation.getId(), "openclaw", "msg-1");
        chatTurnService.finishTurn(
                turn.getId(),
                "openclaw",
                new TokenUsageDetail(10, 20, 5, 2, 37, new BigDecimal("0.000100")));

        AivoiceChatTurn saved = turnMapper.selectById(turn.getId());
        assertThat(saved.getStatus()).isEqualTo(MessageStatus.done);
        assertThat(saved.getInputTokens()).isEqualTo(10);
        assertThat(saved.getOutputTokens()).isEqualTo(20);
        assertThat(saved.getCacheReadTokens()).isEqualTo(5);
        assertThat(saved.getCacheWriteTokens()).isEqualTo(2);
        assertThat(saved.getTotalTokens()).isEqualTo(37);
        assertThat(saved.getEstimatedCostUsd()).isEqualByComparingTo("0.000100");
        assertThat(saved.getClientMsgId()).isEqualTo("msg-1");
    }
}
