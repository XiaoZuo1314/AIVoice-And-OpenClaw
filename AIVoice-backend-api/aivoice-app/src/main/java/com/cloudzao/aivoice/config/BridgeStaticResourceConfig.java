package com.cloudzao.aivoice.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 将服务器本地目录映射为 {@code /static/bridge/**}，宝塔 Java 项目只需反代到 Spring Boot 即可下载安装脚本。
 */
@Configuration
@EnableConfigurationProperties(BridgeStaticProperties.class)
@ConditionalOnProperty(prefix = "aivoice.bridge-static", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BridgeStaticResourceConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(BridgeStaticResourceConfig.class);

    private final BridgeStaticProperties properties;

    public BridgeStaticResourceConfig(BridgeStaticProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void logStaticRoot() {
        if (!StringUtils.hasText(properties.directory())) {
            log.warn("aivoice.bridge-static.directory 未配置，/static/bridge/ 不可用");
            return;
        }
        Path dir = Paths.get(properties.directory());
        if (!Files.isDirectory(dir)) {
            log.warn("Bridge 静态目录不存在: {}（请上传 deploy/artifacts/bridge/ 到该路径）", dir);
        } else {
            log.info("Bridge 静态资源: {} -> {}", properties.pathPattern(), dir.toAbsolutePath());
        }
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        if (!StringUtils.hasText(properties.directory())) {
            return;
        }
        Path dir = Paths.get(properties.directory());
        if (!Files.isDirectory(dir)) {
            return;
        }
        String pattern = StringUtils.hasText(properties.pathPattern())
                ? properties.pathPattern()
                : "/static/bridge/**";
        String location = dir.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler(pattern)
                .addResourceLocations(location)
                .setCachePeriod(300);
    }
}
