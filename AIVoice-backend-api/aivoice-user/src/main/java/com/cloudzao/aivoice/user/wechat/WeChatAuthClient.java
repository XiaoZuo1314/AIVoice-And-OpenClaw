package com.cloudzao.aivoice.user.wechat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 调用微信 {@code sns/jscode2session} 校验小程序 login code。
 */
@Slf4j
public class WeChatAuthClient {

    private static final String CODE2SESSION_URL =
            "https://api.weixin.qq.com/sns/jscode2session";

    private final RestClient restClient;
    private final WeChatProperties properties;
    private final ObjectMapper objectMapper;

    public WeChatAuthClient(WeChatProperties properties) {
        this(RestClient.create(), properties, new ObjectMapper());
    }

    /** 供单元测试注入 Mock RestClient。 */
    WeChatAuthClient(RestClient restClient, WeChatProperties properties) {
        this(restClient, properties, new ObjectMapper());
    }

    WeChatAuthClient(RestClient restClient, WeChatProperties properties, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public WeChatSession code2Session(String code) {
        if (!StringUtils.hasText(code)) {
            throw new WeChatAuthException("WECHAT_AUTH_FAILED", "code must not be blank");
        }
        if (!StringUtils.hasText(properties.appId()) || !StringUtils.hasText(properties.appSecret())) {
            throw new WeChatAuthException("WECHAT_NOT_CONFIGURED", "WeChat app-id/app-secret not configured");
        }
        try {
            String url = UriComponentsBuilder.fromHttpUrl(CODE2SESSION_URL)
                    .queryParam("appid", properties.appId())
                    .queryParam("secret", properties.appSecret())
                    .queryParam("js_code", code.trim())
                    .queryParam("grant_type", "authorization_code")
                    .toUriString();
            // 微信 API 常返回 Content-Type: text/plain，需先读 String 再 Jackson 解析
            String rawBody = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(String.class);
            if (!StringUtils.hasText(rawBody)) {
                throw new WeChatAuthException("WECHAT_AUTH_FAILED", "empty response from WeChat");
            }
            WeChatSessionResponse response = parseWeChatResponse(rawBody);
            if (response.isError()) {
                log.warn("WeChat code2session failed: errcode={}, errmsg={}",
                        response.errcode(), response.errmsg());
                throw new WeChatAuthException("WECHAT_AUTH_FAILED",
                        "WeChat rejected code: " + response.errmsg());
            }
            if (!StringUtils.hasText(response.openid())) {
                throw new WeChatAuthException("WECHAT_AUTH_FAILED", "openid missing in WeChat response");
            }
            return new WeChatSession(response.openid(), response.unionid());
        } catch (WeChatAuthException e) {
            throw e;
        } catch (JsonProcessingException e) {
            log.warn("WeChat code2session response parse failed", e);
            throw new WeChatAuthException("WECHAT_AUTH_FAILED", "invalid response from WeChat", e);
        } catch (ResourceAccessException e) {
            log.warn("WeChat code2session unreachable: {}", e.getMessage());
            throw new WeChatAuthException("WECHAT_UNAVAILABLE",
                    "WeChat API unreachable: " + e.getMessage(), e);
        } catch (Exception e) {
            log.warn("WeChat code2session unexpected error", e);
            throw new WeChatAuthException("WECHAT_UNAVAILABLE",
                    "WeChat API call failed: " + e.getMessage(), e);
        }
    }

    private WeChatSessionResponse parseWeChatResponse(String rawBody) throws JsonProcessingException {
        return objectMapper.readValue(rawBody.trim(), WeChatSessionResponse.class);
    }
}
