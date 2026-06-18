package com.cloudzao.aivoice.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 多轮对话上下文窗口与标题生成配置（v1.8）。
 */
@ConfigurationProperties(prefix = "aivoice.chat")
public record ChatProperties(
        History history,
        Title title
) {
    public ChatProperties {
        if (history == null) {
            history = new History(20, 24_000);
        }
        if (title == null) {
            title = new Title(false, "openclaw");
        }
    }

    public record History(int maxMessages, int maxPromptChars) {
        public History {
            if (maxMessages <= 0) {
                maxMessages = 20;
            }
            if (maxPromptChars <= 0) {
                maxPromptChars = 24_000;
            }
        }
    }

    public record Title(boolean enabled, String model) {
    }
}
