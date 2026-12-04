package com.cinepulse.config;

import com.cinepulse.common.AuthSettings;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.DateTimeFeature;

import java.time.Clock;

/**
 * Core application infrastructure beans: single UTC {@link Clock}, Jackson 3 customizer,
 * cost-12 BCrypt encoder, and immutable {@link AuthSettings} projection.
 */
@Configuration
@EnableConfigurationProperties(AppProperties.class)
public class CoreBeansConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 12);
    }

    @Bean
    public AuthSettings authSettings(AppProperties properties) {
        AppProperties.Security s = properties.security();
        return new AuthSettings(
                s.jwtSecret(),
                s.refreshTokenPepper(),
                s.corsAllowedOrigins(),
                s.mobileAllowedOrigins(),
                s.cookieSecure(),
                s.accessTokenMinutes(),
                s.refreshTokenDays(),
                s.authzCacheSeconds(),
                s.loginRateLimitPerMinute(),
                s.forgotPasswordRateLimitPerMinute(),
                s.passwordResetTtlSeconds()
        );
    }

    @Bean
    public JsonMapperBuilderCustomizer cinepulseJsonMapperCustomizer() {
        return builder -> builder
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(JsonWriteFeature.WRITE_NUMBERS_AS_STRINGS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }
}
