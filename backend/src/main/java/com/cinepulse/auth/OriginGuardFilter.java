package com.cinepulse.auth;

import com.cinepulse.common.AuthSettings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Enforces explicit origin policies before cookie/mobile auth routes:
 * <ul>
 *   <li>On {@code /api/v1/mobile/**}: rejects requests presenting an {@code Origin} outside {@code mobileAllowedOrigins} with 403.
 *   Note: HTTP Origin headers do not cryptographically prove an unmodified APK binary (Play Integrity attestation is out of scope).</li>
 *   <li>On cookie mutation endpoints {@code /api/v1/users/refresh} and {@code /api/v1/users/logout}:
 *   requires a present {@code Origin} matching {@code corsAllowedOrigins}, rejecting missing/unknown origins with 403.</li>
 * </ul>
 */
public class OriginGuardFilter extends OncePerRequestFilter {

    private final AuthSettings authSettings;
    private final AccessDeniedHandler accessDeniedHandler;

    public OriginGuardFilter(AuthSettings authSettings, AccessDeniedHandler accessDeniedHandler) {
        this.authSettings = authSettings;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String origin = request.getHeader(HttpHeaders.ORIGIN);

        if (path != null && path.startsWith("/api/v1/mobile/")) {
            if (StringUtils.hasText(origin) && !authSettings.mobileAllowedOrigins().contains(origin.trim())) {
                accessDeniedHandler.handle(
                        request,
                        response,
                        new AccessDeniedException("Origin not permitted on mobile authentication route")
                );
                return;
            }
        } else if (("/api/v1/users/refresh".equals(path) || "/api/v1/users/logout".equals(path))
                && HttpMethod.POST.matches(request.getMethod())) {
            if (!StringUtils.hasText(origin) || !authSettings.corsAllowedOrigins().contains(origin.trim())) {
                accessDeniedHandler.handle(
                        request,
                        response,
                        new AccessDeniedException("Missing or disallowed Origin header for cookie auth endpoint")
                );
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}
