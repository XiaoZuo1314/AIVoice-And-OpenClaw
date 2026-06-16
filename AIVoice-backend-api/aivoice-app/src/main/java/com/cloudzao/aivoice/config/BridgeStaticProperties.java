package com.cloudzao.aivoice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Bridge 安装包静态资源目录（供 curl 下载 install.sh / jar，无需 Nginx 单独配置）。
 */
@ConfigurationProperties(prefix = "aivoice.bridge-static")
public record BridgeStaticProperties(
        boolean enabled,
        String directory,
        String pathPattern
) {
}
