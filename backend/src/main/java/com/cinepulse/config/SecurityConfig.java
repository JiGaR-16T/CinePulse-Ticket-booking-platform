package com.cinepulse.config;

import com.cinepulse.auth.AuthzCacheService;
import com.cinepulse.auth.JwtAuthenticationFilter;
import com.cinepulse.auth.JwtService;
import com.cinepulse.auth.OriginGuardFilter;
import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.RequestCorrelationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

/**
 * Stateless security filter chain enforcing JWT Bearer authentication with {@code authz_version}
 * invalidation, platform-separated CORS/Origin guards, ADMIN RBAC on {@code /api/v1/admin/**},
 * and default-deny on unmatched paths with RFC 9457 ProblemDetail error responses.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final CorsConfigurationSource corsConfigurationSource;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final Environment environment;
    private final AuthSettings authSettings;
    private final AppProperties appProperties;
    private final ObjectProvider<JwtService> jwtServiceProvider;
    private final ObjectProvider<AuthzCacheService> authzCacheServiceProvider;

    public SecurityConfig(
            CorsConfigurationSource corsConfigurationSource,
            JsonMapper jsonMapper,
            Clock clock,
            Environment environment,
            AuthSettings authSettings,
            AppProperties appProperties,
            ObjectProvider<JwtService> jwtServiceProvider,
            ObjectProvider<AuthzCacheService> authzCacheServiceProvider
    ) {
        this.corsConfigurationSource = corsConfigurationSource;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.environment = environment;
        this.authSettings = authSettings;
        this.appProperties = appProperties;
        this.jwtServiceProvider = jwtServiceProvider;
        this.authzCacheServiceProvider = authzCacheServiceProvider;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        boolean isDev = environment.acceptsProfiles(Profiles.of("dev"));
        AuthenticationEntryPoint entryPoint = problemAuthenticationEntryPoint();
        AccessDeniedHandler deniedHandler = problemAccessDeniedHandler();

        boolean isSmoke = environment.acceptsProfiles(Profiles.of("foundation-smoke"));
        OriginGuardFilter originGuardFilter = new OriginGuardFilter(authSettings, deniedHandler);
        JwtService jwtService = isSmoke ? null : jwtServiceProvider.getIfAvailable();
        JwtAuthenticationFilter jwtFilter = jwtService != null
                ? new JwtAuthenticationFilter(jwtService, authzCacheServiceProvider, entryPoint)
                : null;

        http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Bearer APIs are stateless; /users/refresh & /users/logout enforce Origin + double-submit X-XSRF-TOKEN
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer ->
                                referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hsts -> hsts
                                .maxAgeInSeconds(31536000)
                                .includeSubDomains(true))
                        .permissionsPolicyHeader(permissions ->
                                permissions.policy("camera=(), microphone=(), geolocation=()"))
                        .contentSecurityPolicy(csp ->
                                csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler)
                )
                .addFilterBefore(originGuardFilter, CorsFilter.class)
                .addFilterAfter(
                        new WebhookRawBodyFilter(appProperties.whatsapp().webhookMaxBodyBytes(), jsonMapper, clock),
                        OriginGuardFilter.class
                );

        if (jwtFilter != null) {
            http.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        }

        http.authorizeHttpRequests(auth -> {
            auth.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info")
                    .permitAll();
            if (isDev) {
                auth.requestMatchers(HttpMethod.GET,
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs/**")
                        .permitAll();
            }
            auth.requestMatchers(HttpMethod.POST,
                            "/api/v1/users/register",
                            "/api/v1/users/login",
                            "/api/v1/users/refresh",
                            "/api/v1/users/logout",
                            "/api/v1/users/forgot-password",
                            "/api/v1/users/reset-password",
                            "/api/v1/mobile/auth/**")
                    .permitAll();
            auth.requestMatchers(HttpMethod.GET,
                            "/api/v1/config/booking-window",
                            "/api/v1/cities", "/api/v1/cities/**",
                            "/api/v1/genres", "/api/v1/genres/**",
                            "/api/v1/languages", "/api/v1/languages/**",
                            "/api/v1/formats", "/api/v1/formats/**",
                            "/api/v1/offers", "/api/v1/offers/**",
                            "/api/v1/events", "/api/v1/events/*",
                            "/api/v1/food/menu",
                            "/api/v1/movies/**",
                            "/api/v1/tmdb/**",
                            "/api/v1/theaters/**",
                            "/api/v1/shows/**",
                            "/api/v1/movies/*/reviews")
                    .permitAll();
            // Signature verification for provider webhooks will be enforced by the dedicated webhook controller/filter in a later prompt.
            auth.requestMatchers("/api/v1/webhooks/**").permitAll();
            auth.requestMatchers("/api/v1/admin/**").hasRole("ADMIN");
            auth.requestMatchers("/api/v1/**").authenticated();
            auth.anyRequest().denyAll();
        });

        return http.build();
    }

    @Bean
    public AuthenticationEntryPoint problemAuthenticationEntryPoint() {
        return (request, response, authException) -> writeProblemResponse(
                request,
                response,
                HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED",
                "Authentication is required to access this resource"
        );
    }

    @Bean
    public AccessDeniedHandler problemAccessDeniedHandler() {
        return (request, response, accessDeniedException) -> writeProblemResponse(
                request,
                response,
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "Access is denied"
        );
    }

    private void writeProblemResponse(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String code,
            String detail
    ) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("https://cinepulse.local/problems/" + status.value()));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", code);
        problem.setProperty("requestId", RequestCorrelationFilter.currentOrGenerate(request));
        problem.setProperty("timestamp", Instant.now(clock));

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }
}
