package com.cloudzao.aivoice.user.wechat;

/**
 * code2session 成功后的会话信息（不含 session_key）。
 */
public record WeChatSession(
        String openid,
        String unionid
) {
}
