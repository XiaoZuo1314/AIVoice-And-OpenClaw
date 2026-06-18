package com.cloudzao.aivoice.user.domain;

/**
 * 消息生命周期状态。
 * <ul>
 *   <li>{@link #generating} 流式 / 异步过程中 assistant 占位</li>
 *   <li>{@link #done}       正常完成（user 消息天然 done）</li>
 *   <li>{@link #aborted}    客户端断开 / 主动取消</li>
 *   <li>{@link #error}      上游或后端异常</li>
 * </ul>
 */
public enum MessageStatus {
    generating,
    done,
    aborted,
    error
}
