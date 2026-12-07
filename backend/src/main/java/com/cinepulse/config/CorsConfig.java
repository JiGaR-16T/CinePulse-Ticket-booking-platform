package com.cinepulse.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.List;

/**
 * Route-separated explicit origin CORS configuration:
 * <ul>
 *   <li>{@code /api/v1/mobile/**} permits {@code mobileAllowedOrigins} with {@code allowCredentials=false}.</li>
 *   <li>{@code /api/v1/users/**} permits {@code corsAllowedOrigins} with {@code allowCredentials=true} for Web cookie auth.</li>
 *   <li>All other {@code /api/v1/**} routes permit {@code corsAllowedOrigins} with {@code allowCredentials=false}.</li>
 * </ul>
 * Rejects wildcard origins cleanly.
 */
@Configuration
public class CorsConfig {

    private static final List<String> ALLOWED_METHODS =
            List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

    private static final List<String> ALLOWED_HEADERS =
            List.of("Authorization", "Content-Type", "Idempotency-Key", "X-XSRF-TOKEN");

    private static final List<String> EXPOSED_HEADERS =
            List.of("Retry-After", "X-Request-Id");

    private final AppProperties properties;

    public CorsConfig(AppProperties properties) {
        this.properties = properties;
    }

    public static CorsConfiguration buildExplicitCorsConfiguration(
            List<String> rawOrigins,
            boolean allowCredentials
    ) {
        List<String> validated = new ArrayList<>();
        if (rawOrigins != null) {
            for (String origin : rawOrigins) {
                if (!StringUtils.hasText(origin)) {
                    continue;
                }
                String trimmed = origin.trim();
                if (trimmed.contains("*")) {
                    throw new IllegalStateException(
                            "Wildcard CORS origin is prohibited: '" + trimmed + "'"
                    );
                }
                validated.add(trimmed);
            }
        }
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(validated);
        config.setAllowedMethods(ALLOWED_METHODS);
        config.setAllowedHeaders(ALLOWED_HEADERS);
        config.setExposedHeaders(EXPOSED_HEADERS);
        config.setAllowCredentials(allowCredentials);
        config.setMaxAge(3600L);
        return config;
    }

    public CorsConfigurationSource webCorsConfigurationSource() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(
                "/api/v1/users/**",
                buildExplicitCorsConfiguration(properties.security().corsAllowedOrigins(), true)
        );
        source.registerCorsConfiguration(
                "/**",
                buildExplicitCorsConfiguration(properties.security().corsAllowedOrigins(), false)
        );
        return source;
    }

    public CorsConfigurationSource mobileCorsConfigurationSource() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // Disable browser CORS on external webhook callbacks (server-to-server only).
        source.registerCorsConfiguration(
                "/api/v1/webhooks/**",
                new CorsConfiguration()
        );
        source.registerCorsConfiguration(
                "/api/v1/mobile/**",
                buildExplicitCorsConfiguration(properties.security().mobileAllowedOrigins(), false)
        );
        return source;
    }

    @Bean
    @Primary
    public CorsConfigurationSource corsConfigurationSource() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // Disable browser CORS on external webhook callbacks (server-to-server only).
        source.registerCorsConfiguration(
                "/api/v1/webhooks/**",
                new CorsConfiguration()
        );
        source.registerCorsConfiguration(
                "/api/v1/mobile/**",
                buildExplicitCorsConfiguration(properties.security().mobileAllowedOrigins(), false)
        );
        source.registerCorsConfiguration(
                "/api/v1/users/**",
                buildExplicitCorsConfiguration(properties.security().corsAllowedOrigins(), true)
        );
        source.registerCorsConfiguration(
                "/api/v1/**",
                buildExplicitCorsConfiguration(properties.security().corsAllowedOrigins(), false)
        );
        return source;
    }
}
