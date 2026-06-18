package com.cloudzao.aivoice.user.domain;

/**
 * 会话生命周期状态。软删模型：deleted 仅打标，定期由清理脚本物理删除。
 */
public enum ConversationStatus {
    active,
    archived,
    deleted
}
