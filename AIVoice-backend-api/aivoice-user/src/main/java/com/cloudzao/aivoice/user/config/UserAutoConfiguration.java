package com.cloudzao.aivoice.user.config;

import com.cloudzao.aivoice.user.auth.AdminCredentialsProperties;
import com.cloudzao.aivoice.user.auth.JwtProperties;
import com.cloudzao.aivoice.user.wechat.WeChatAuthClient;
import com.cloudzao.aivoice.user.wechat.WeChatProperties;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({
        UserAuthProperties.class,
        JwtProperties.class,
        AdminCredentialsProperties.class,
        WeChatProperties.class
})
@MapperScan("com.cloudzao.aivoice.user.mapper")
public class UserAutoConfiguration {

    @Bean
    WeChatAuthClient weChatAuthClient(WeChatProperties properties) {
        return new WeChatAuthClient(properties);
    }
}
