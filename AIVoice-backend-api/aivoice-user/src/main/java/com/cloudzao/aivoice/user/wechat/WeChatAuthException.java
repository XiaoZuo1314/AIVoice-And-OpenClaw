package com.cloudzao.aivoice.user.wechat;

/**
 * 微信 code2session 失败（无效 code、配置错误、网络异常等）。
 */
public class WeChatAuthException extends RuntimeException {

    private final String code;

    public WeChatAuthException(String code, String message) {
        super(message);
        this.code = code;
    }

    public WeChatAuthException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
