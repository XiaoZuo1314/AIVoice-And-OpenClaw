package com.cloudzao.aivoice.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.cloudzao.aivoice.user.domain.ConversationStatus;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 用户对话会话（v2.0）。元数据 + OpenClaw session key；正文由 App 本地与 OpenClaw 本机维护。
 */
@TableName("aivoice_conversation")
@Getter
@Setter
@NoArgsConstructor
public class AivoiceConversation {

    public static final String SESSION_KEY_PREFIX = "aivoice:conv:";

    @TableId(type = IdType.INPUT)
    private UUID id;

    private UUID userId;

    /** 会话所属 device_id；列表与用量按设备过滤。 */
    private String deviceId;

    /** OpenClaw 路由键，格式 {@link #SESSION_KEY_PREFIX}{id}。 */
    private String openclawSessionKey;

    private String title;

    /** 会话默认模型；NULL = 使用 openclaw.default-model。 */
    private String model;

    /** 会话默认 system prompt；NULL = 使用 ChatService 内置默认人设。 */
    private String systemPrompt;

    private ConversationStatus status;

    private LocalDateTime lastMessageAt;

    /** 乐观锁版本号，MyBatis-Plus 自动 +1。 */
    @Version
    private Integer version;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public static AivoiceConversation create(
            UUID userId, String deviceId, String title, String model, String systemPrompt) {
        AivoiceConversation c = new AivoiceConversation();
        c.id = UUID.randomUUID();
        c.userId = userId;
        c.deviceId = deviceId;
        c.openclawSessionKey = SESSION_KEY_PREFIX + c.id;
        c.title = title;
        c.model = model;
        c.systemPrompt = systemPrompt;
        c.status = ConversationStatus.active;
        c.version = 0;
        LocalDateTime now = LocalDateTime.now();
        c.createdAt = now;
        c.updatedAt = now;
        return c;
    }
}
