package com.cloudzao.aivoice.conversation;

import com.cloudzao.aivoice.common.usage.TokenUsageDetail;
import com.cloudzao.aivoice.user.entity.AivoiceConversation;
import com.cloudzao.aivoice.user.entity.AivoiceUser;
import com.cloudzao.aivoice.user.mapper.AivoiceUserMapper;
import com.cloudzao.aivoice.user.service.ChatTurnService;
import com.cloudzao.aivoice.user.service.ConversationService;
import com.cloudzao.aivoice.user.service.UsageAggregationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class UsageAggregationIntegrationTest {

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private ChatTurnService chatTurnService;

    @Autowired
    private UsageAggregationService usageAggregationService;

    @Autowired
    private AivoiceUserMapper userMapper;

    @Test
    void summarizeToday_aggregatesByDevice() {
        AivoiceUser user = new AivoiceUser("usage-user");
        userMapper.insert(user);
        UUID userId = user.getId();
        String deviceId = "device-usage-1";

        AivoiceConversation conv1 = conversationService.create(userId, deviceId, null, null, null);
        AivoiceConversation conv2 = conversationService.create(userId, deviceId, null, null, null);

        finishTurn(conv1.getId(), 10, 20, 1, 1, 32, "0.000050");
        finishTurn(conv2.getId(), 5, 5, 0, 0, 10, "0.000020");

        TokenUsageDetail summary = usageAggregationService.summarizeToday(deviceId);
        assertThat(summary.inputTokens()).isEqualTo(15);
        assertThat(summary.outputTokens()).isEqualTo(25);
        assertThat(summary.cacheReadTokens()).isEqualTo(1);
        assertThat(summary.cacheWriteTokens()).isEqualTo(1);
        assertThat(summary.totalTokens()).isEqualTo(42);
        assertThat(summary.estimatedCostUsd()).isEqualByComparingTo("0.000070");
    }

    private void finishTurn(
            UUID conversationId,
            int input,
            int output,
            int cacheRead,
            int cacheWrite,
            int total,
            String cost) {
        var turn = chatTurnService.createPlaceholder(conversationId, "openclaw", UUID.randomUUID().toString());
        chatTurnService.finishTurn(
                turn.getId(),
                "openclaw",
                new TokenUsageDetail(input, output, cacheRead, cacheWrite, total, new BigDecimal(cost)));
    }
}
