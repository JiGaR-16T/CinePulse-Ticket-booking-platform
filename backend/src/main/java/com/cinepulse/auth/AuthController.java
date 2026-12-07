package com.cinepulse.auth;

import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.UnauthorizedException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Web authentication endpoints issuing refresh tokens strictly inside {@code HttpOnly; SameSite=Lax} cookies
 * alongside double-submit {@code XSRF-TOKEN} CSRF protection (never returning refresh tokens in JSON).
 */
@RestController
@RequestMapping("/api/v1/users")
@Profile("!foundation-smoke")
public class AuthController {

    public static final String REFRESH_COOKIE_NAME = "cinepulse_refresh";
    public static final String XSRF_COOKIE_NAME = "XSRF-TOKEN";
    public static final String XSRF_HEADER_NAME = "X-XSRF-TOKEN";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AuthService authService;
    private final AuthSettings authSettings;
    private final JsonMapper jsonMapper;

    public AuthController(AuthService authService, AuthSettings authSettings, JsonMapper jsonMapper) {
        this.authService = authService;
        this.authSettings = authSettings;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthDtos.RegisterResponse> register(
            @Valid @RequestBody AuthDtos.RegisterRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthDtos.WebLoginResponse> login(
            @Valid @RequestBody AuthDtos.LoginRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse
    ) {
        AuthService.LoginBundle bundle = authService.login(
                request.email(),
                request.password(),
                servletRequest.getRemoteAddr(),
                "WEB"
        );
        String xsrfToken = random128BitHex();
        writeAuthCookies(servletResponse, bundle.refreshToken(), xsrfToken);
        return ResponseEntity.ok(new AuthDtos.WebLoginResponse(
                bundle.accessToken(),
                "Bearer",
                bundle.expiresInSec(),
                bundle.user(),
                xsrfToken
        ));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthDtos.WebLoginResponse> refresh(
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse,
            @RequestHeader(name = XSRF_HEADER_NAME, required = false) String xsrfHeader
    ) {
        validateDoubleSubmitCsrf(servletRequest, xsrfHeader);
        String refreshCookie = extractCookie(servletRequest, REFRESH_COOKIE_NAME);
        if (refreshCookie == null || refreshCookie.isBlank()) {
            throw new UnauthorizedException("MISSING_REFRESH_COOKIE", "Refresh token cookie is required");
        }
        AuthService.LoginBundle bundle = authService.refresh(refreshCookie, "WEB");
        String xsrfToken = random128BitHex();
        writeAuthCookies(servletResponse, bundle.refreshToken(), xsrfToken);
        return ResponseEntity.ok(new AuthDtos.WebLoginResponse(
                bundle.accessToken(),
                "Bearer",
                bundle.expiresInSec(),
                bundle.user(),
                xsrfToken
        ));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse,
            @RequestHeader(name = XSRF_HEADER_NAME, required = false) String xsrfHeader,
            @RequestParam(name = "allSessions", defaultValue = "false") boolean allSessionsParam
    ) throws IOException {
        validateDoubleSubmitCsrf(servletRequest, xsrfHeader);
        String refreshCookie = extractCookie(servletRequest, REFRESH_COOKIE_NAME);
        if (refreshCookie == null || refreshCookie.isBlank()) {
            throw new UnauthorizedException("MISSING_REFRESH_COOKIE", "Refresh token cookie is required");
        }
        boolean bodyAllSessions = parseOptionalLogoutAllSessions(servletRequest);
        boolean allSessions = allSessionsParam || bodyAllSessions;
        authService.logout(refreshCookie, allSessions, "WEB");
        clearAuthCookies(servletResponse);
        return ResponseEntity.noContent().build();
    }

    private boolean parseOptionalLogoutAllSessions(HttpServletRequest servletRequest) throws IOException {
        long contentLength = servletRequest.getContentLengthLong();
        if (contentLength > 4096) {
            throw new BadRequestException("REQUEST_TOO_LARGE", "Logout request body is too large");
        }
        if (contentLength == 0) {
            return false;
        }
        byte[] rawBody = servletRequest.getInputStream().readNBytes(4097);
        if (rawBody.length > 4096) {
            throw new BadRequestException("REQUEST_TOO_LARGE", "Logout request body is too large");
        }
        if (rawBody.length == 0) {
            return false;
        }
        try {
            AuthDtos.LogoutRequest parsed = jsonMapper.readValue(rawBody, AuthDtos.LogoutRequest.class);
            return parsed != null && Boolean.TRUE.equals(parsed.allSessions());
        } catch (RuntimeException ex) {
            throw new BadRequestException("MALFORMED_REQUEST", "Malformed JSON request body");
        }
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<AuthDtos.ForgotPasswordResponse> forgotPassword(
            @Valid @RequestBody AuthDtos.ForgotPasswordRequest request,
            HttpServletRequest servletRequest
    ) {
        return ResponseEntity.ok(authService.forgotPassword(request, servletRequest.getRemoteAddr()));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<AuthDtos.ResetPasswordResponse> resetPassword(
            @Valid @RequestBody AuthDtos.ResetPasswordRequest request
    ) {
        return ResponseEntity.ok(authService.resetPassword(request));
    }

    private void validateDoubleSubmitCsrf(HttpServletRequest request, String headerValue) {
        String cookieValue = extractCookie(request, XSRF_COOKIE_NAME);
        if (cookieValue == null || cookieValue.isBlank() || headerValue == null || headerValue.isBlank()) {
            throw new ForbiddenException("CSRF_TOKEN_INVALID", "Missing or invalid CSRF token");
        }
        byte[] a = cookieValue.getBytes(StandardCharsets.UTF_8);
        byte[] b = headerValue.trim().getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(a, b)) {
            throw new ForbiddenException("CSRF_TOKEN_INVALID", "Missing or invalid CSRF token");
        }
    }

    private void writeAuthCookies(HttpServletResponse response, String rawRefreshToken, String xsrfToken) {
        Duration maxAge = Duration.ofDays(authSettings.refreshTokenDays());
        ResponseCookie refreshCookie = ResponseCookie.from(REFRESH_COOKIE_NAME, rawRefreshToken)
                .httpOnly(true)
                .secure(authSettings.cookieSecure())
                .sameSite("Lax")
                .path("/api/v1/users")
                .maxAge(maxAge)
                .build();

        ResponseCookie xsrfCookie = ResponseCookie.from(XSRF_COOKIE_NAME, xsrfToken)
                .httpOnly(false)
                .secure(authSettings.cookieSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, xsrfCookie.toString());
    }

    private void clearAuthCookies(HttpServletResponse response) {
        ResponseCookie refreshClear = ResponseCookie.from(REFRESH_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(authSettings.cookieSecure())
                .sameSite("Lax")
                .path("/api/v1/users")
                .maxAge(0)
                .build();

        ResponseCookie xsrfClear = ResponseCookie.from(XSRF_COOKIE_NAME, "")
                .httpOnly(false)
                .secure(authSettings.cookieSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(0)
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, refreshClear.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, xsrfClear.toString());
    }

    private static String extractCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (name.equals(c.getName())) {
                return c.getValue();
            }
        }
        return null;
    }

    private static String random128BitHex() {
        byte[] bytes = new byte[16];
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
