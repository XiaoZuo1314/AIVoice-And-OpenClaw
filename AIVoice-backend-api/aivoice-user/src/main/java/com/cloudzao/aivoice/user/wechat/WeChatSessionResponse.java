package com.cloudzao.aivoice.user.wechat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 微信 jscode2session 响应体。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WeChatSessionResponse(
        @JsonProperty("openid") String openid,
        @JsonProperty("session_key") String sessionKey,
        @JsonProperty("unionid") String unionid,
        @JsonProperty("errcode") Integer errcode,
        @JsonProperty("errmsg") String errmsg
) {
    public boolean isError() {
        return errcode != null && errcode != 0;
    }
}
