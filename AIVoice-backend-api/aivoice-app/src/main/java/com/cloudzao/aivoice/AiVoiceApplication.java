package com.cloudzao.aivoice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

/**
 * AIVoice 应用启动类。
 * <p>
 * 通过 {@code @SpringBootApplication} 自动扫描 {@code com.cloudzao.aivoice} 及其所有子包，
 * 聚合 aivoice-common / aivoice-user / aivoice-agent 三个模块的 Bean。
 * </p>
 * <p>
 * 排除 {@link UserDetailsServiceAutoConfiguration}：我们用 JWT 自管理鉴权，
 * 不需要 Spring Security 默认生成的 InMemoryUserDetailsManager。
 * </p>
 *
 * @author cloudzao
 * @date 2026-06-11
 */
@SpringBootApplication(exclude = {UserDetailsServiceAutoConfiguration.class})
public class AiVoiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiVoiceApplication.class, args);
    }
}
