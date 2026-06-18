package com.cloudzao.aivoice.user.wechat;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 微信小程序登录配置（code2session）。
 */
@ConfigurationProperties(prefix = "aivoice.wechat")
public record WeChatProperties(
        String appId,
        String appSecret
) {
}
