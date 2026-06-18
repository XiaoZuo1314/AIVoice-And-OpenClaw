package com.cloudzao.aivoice.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Bridge 安装命令拼装用的公网地址（供 C 端 bind-and-provision 返回 curl/iwr 命令）。
 */
@ConfigurationProperties(prefix = "aivoice.bridge-public")
public record BridgePublicProperties(
        String baseUrl,
        String relayUrl
) {
    public BridgePublicProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "http://127.0.0.1:8080";
        }
        if (relayUrl == null || relayUrl.isBlank()) {
            relayUrl = "ws://127.0.0.1:8080/api/v1/relay/bridge";
        }
        baseUrl = baseUrl.replaceAll("/+$", "");
    }
}
