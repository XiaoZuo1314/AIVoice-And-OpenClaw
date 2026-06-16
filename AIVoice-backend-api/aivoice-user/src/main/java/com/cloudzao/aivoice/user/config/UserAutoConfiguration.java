package com.cloudzao.aivoice.user.config;

import com.cloudzao.aivoice.user.auth.AdminCredentialsProperties;
import com.cloudzao.aivoice.user.auth.JwtProperties;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({
        UserAuthProperties.class,
        JwtProperties.class,
        AdminCredentialsProperties.class
})
@MapperScan("com.cloudzao.aivoice.user.mapper")
public class UserAutoConfiguration {
}
