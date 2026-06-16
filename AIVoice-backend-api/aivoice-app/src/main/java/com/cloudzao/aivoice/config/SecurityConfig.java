package com.cloudzao.aivoice.config;

import com.cloudzao.aivoice.user.auth.JwtAuthenticationFilter;
import com.cloudzao.aivoice.user.auth.ProblemAccessDeniedHandler;
import com.cloudzao.aivoice.user.auth.ProblemAuthenticationEntryPoint;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Spring Security 双链路：
 * <ul>
 *   <li>{@link #adminChain(HttpSecurity, JwtAuthenticationFilter, ProblemAuthenticationEntryPoint, ProblemAccessDeniedHandler)
 *        adminChain}：仅匹配 {@code /api/v1/admin/**}，强制 Bearer JWT</li>
 *   <li>{@link #defaultChain(HttpSecurity) defaultChain}：其余请求 permitAll，
 *       chat 仍由现有 {@code ApiKeyAuthFilter} 守门</li>
 * </ul>
 *
 * <p>放在 aivoice-app 而不是 aivoice-user，避免 user 模块单测时强制引入 Security 上下文。</p>
 */
@Configuration
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT"
)
public class SecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain adminChain(HttpSecurity http,
                                   JwtAuthenticationFilter jwtFilter,
                                   ProblemAuthenticationEntryPoint entryPoint,
                                   ProblemAccessDeniedHandler accessDeniedHandler) throws Exception {
        http.securityMatcher("/api/v1/admin/**")
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain defaultChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }

    /**
     * 阻止 Spring Boot 把 {@link JwtAuthenticationFilter} 作为顶层 servlet filter 在 {@code /*}
     * 上重复自动注册（它只应该在 admin SecurityFilterChain 中通过 {@code addFilterBefore} 起作用）。
     */
    @Bean
    FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthFilterAutoRegistrationDisabler(
            JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }
}
