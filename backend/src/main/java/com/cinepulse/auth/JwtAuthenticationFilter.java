package com.cinepulse.auth;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.UnauthorizedException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Verifies Bearer HS256 JWT tokens against live/cached {@code authz_version} state and populates
 * {@link AuthenticatedUser} using the authoritative database role. Invalid or stale tokens fail
 * immediately with HTTP 401 RFC 9457 ProblemDetail even on public routes.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final ObjectProvider<AuthzCacheService> authzCacheServiceProvider;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            ObjectProvider<AuthzCacheService> authzCacheServiceProvider,
            AuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.jwtService = jwtService;
        this.authzCacheServiceProvider = authzCacheServiceProvider;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawToken = header.substring(BEARER_PREFIX.length()).trim();
        if (rawToken.isEmpty()) {
            rejectInvalidToken(request, response, "Bearer token is empty");
            return;
        }

        try {
            JwtService.VerifiedClaims claims = jwtService.parseAndValidate(rawToken);
            AuthzCacheService authzCache = authzCacheServiceProvider.getIfAvailable();
            if (authzCache == null) {
                rejectInvalidToken(request, response, "Authorization verifier unavailable");
                return;
            }
            AuthzCacheService.AuthzState state = authzCache.getCurrentAuthzState(claims.uid())
                    .orElseThrow(() -> new UnauthorizedException("INVALID_TOKEN", "User account no longer exists"));
            if (!state.active() || state.authzVersion() != claims.authzVersion()) {
                rejectInvalidToken(request, response, "Access token invalidated or user deactivated");
                return;
            }

            AuthenticatedUser principal = new AuthenticatedUser(claims.uid(), state.role());
            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + state.role()))
            );
            SecurityContextHolder.getContext().setAuthentication(auth);
            filterChain.doFilter(request, response);
        } catch (UnauthorizedException ex) {
            rejectInvalidToken(request, response, ex.getMessage());
        }
    }

    private void rejectInvalidToken(HttpServletRequest request, HttpServletResponse response, String message)
            throws IOException, ServletException {
        SecurityContextHolder.clearContext();
        authenticationEntryPoint.commence(request, response, new BadCredentialsException(message));
    }
}
