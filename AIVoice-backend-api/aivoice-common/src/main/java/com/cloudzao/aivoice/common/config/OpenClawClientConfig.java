package com.cloudzao.aivoice.common.config;

import com.cloudzao.aivoice.common.usage.UsagePricingProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * OpenClaw 客户端 Spring 配置类。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@EnableConfigurationProperties({
        OpenClawProperties.class,
        ChatProperties.class,
        UsagePricingProperties.class,
        BridgePublicProperties.class
})
public class OpenClawClientConfig {

    private final OpenClawProperties properties;

    @PostConstruct
    void validate() {
        String transport = resolveTransport();
        if ("http".equals(transport)) {
            validateHttpMode();
        } else if ("relay".equals(transport)) {
            validateRelayMode();
        } else {
            throw new IllegalStateException(
                    "openclaw.transport must be 'http' or 'relay', got: " + transport);
        }
    }

    private void validateHttpMode() {
        if (!StringUtils.hasText(properties.baseUrl())) {
            throw new IllegalStateException(
                    "openclaw.base-url must not be empty when transport=http");
        }
        if (!StringUtils.hasText(properties.token())) {
            throw new IllegalStateException(
                    "openclaw.token must not be empty when transport=http");
        }
        validateEndpointAndTimeout();
        log.info("OpenClaw HTTP client configured: baseUrl={}, defaultModel={}",
                properties.baseUrl(), properties.defaultModel());
    }

    private void validateRelayMode() {
        validateEndpointAndTimeout();
        log.info("OpenClaw relay transport configured: defaultModel={}", properties.defaultModel());
    }

    private void validateEndpointAndTimeout() {
        if (properties.endpoint() == null
                || !StringUtils.hasText(properties.endpoint().chat())
                || !StringUtils.hasText(properties.endpoint().models())) {
            throw new IllegalStateException("openclaw.endpoint.chat and openclaw.endpoint.models must be set");
        }
        if (properties.timeout() == null
                || properties.timeout().connect() == null
                || properties.timeout().read() == null) {
            throw new IllegalStateException("openclaw.timeout.connect and openclaw.timeout.read must be set");
        }
    }

    private String resolveTransport() {
        if (StringUtils.hasText(properties.transport())) {
            return properties.transport().trim().toLowerCase();
        }
        return "http";
    }

    @Bean
    @ConditionalOnProperty(name = "openclaw.transport", havingValue = "http", matchIfMissing = true)
    public RestClient openClawRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) properties.timeout().connect().toMillis());
        factory.setReadTimeout((int) properties.timeout().read().toMillis());

        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.token())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }
}
