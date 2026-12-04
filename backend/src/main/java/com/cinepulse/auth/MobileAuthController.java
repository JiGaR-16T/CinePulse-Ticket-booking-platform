package com.cinepulse.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dedicated Capacitor 8 Android APK authentication endpoints returning rotating refresh tokens in JSON
 * for Android Keystore encrypted storage ({@code @aparajita/capacitor-secure-storage}).
 * <p>
 * Security Honesty Note: Browser web origins are blocked by {@code OriginGuardFilter} and CORS,
 * which prevents XSS from cross-origin browser requests; however, HTTP {@code Origin} headers
 * alone do not cryptographically prove a genuine unmodified APK binary (Play Integrity attestation is outside scope).
 */
@RestController
@RequestMapping("/api/v1/mobile/auth")
@Profile("!foundation-smoke")
public class MobileAuthController {

    private final AuthService authService;

    public MobileAuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthDtos.MobileAuthResponse> login(
            @Valid @RequestBody AuthDtos.LoginRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthService.LoginBundle bundle = authService.login(
                request.email(),
                request.password(),
                servletRequest.getRemoteAddr(),
                "MOBILE_APK"
        );
        return ResponseEntity.ok(new AuthDtos.MobileAuthResponse(
                bundle.accessToken(),
                bundle.refreshToken(),
                "Bearer",
                bundle.expiresInSec(),
                bundle.user()
        ));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthDtos.MobileAuthResponse> refresh(
            @Valid @RequestBody AuthDtos.MobileRefreshRequest request
    ) {
        AuthService.LoginBundle bundle = authService.refresh(request.refreshToken(), "MOBILE_APK");
        return ResponseEntity.ok(new AuthDtos.MobileAuthResponse(
                bundle.accessToken(),
                bundle.refreshToken(),
                "Bearer",
                bundle.expiresInSec(),
                bundle.user()
        ));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Valid @RequestBody AuthDtos.MobileRefreshRequest request
    ) {
        authService.logout(request.refreshToken(), false, "MOBILE_APK");
        return ResponseEntity.noContent().build();
    }
}
