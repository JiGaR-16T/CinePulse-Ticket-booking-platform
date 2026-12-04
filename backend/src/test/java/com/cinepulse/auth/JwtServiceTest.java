package com.cinepulse.auth;

import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.UnauthorizedException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.PlainHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "cinepulse-jwt-unit-test-secret-key-32-bytes!";
    private static final Instant FIXED_NOW = Instant.parse("2026-12-04T12:00:00Z");

    private final AuthSettings settings = new AuthSettings(
            SECRET,
            "cinepulse-pepper-test-32-bytes-minimum!",
            List.of("http://localhost:5173"),
            List.of("https://localhost"),
            false,
            15,
            7,
            60,
            10,
            5,
            900
    );

    private final JwtService jwtService = new JwtService(settings, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

    @Test
    void issuesAndValidatesHs256AccessTokenWithExpectedClaims() throws Exception {
        String token = jwtService.issueAccessToken(42L, "USER", 3L);

        JWTClaimsSet rawClaims = SignedJWT.parse(token).getJWTClaimsSet();
        assertThat(rawClaims.getSubject()).isEqualTo("42");
        assertThat(rawClaims.getLongClaim("uid")).isEqualTo(42L);
        assertThat(rawClaims.getStringClaim("role")).isEqualTo("USER");
        assertThat(rawClaims.getLongClaim("ver")).isEqualTo(3L);
        assertThat(rawClaims.getClaim("authz_version")).isNull();
        assertThat(rawClaims.getIssueTime().toInstant()).isEqualTo(FIXED_NOW);
        assertThat(rawClaims.getExpirationTime().toInstant()).isEqualTo(FIXED_NOW.plusSeconds(900));
        assertThat(rawClaims.getJWTID()).isNotBlank();

        JwtService.VerifiedClaims verified = jwtService.parseAndValidate(token);
        assertThat(verified.uid()).isEqualTo(42L);
        assertThat(verified.role()).isEqualTo("USER");
        assertThat(verified.authzVersion()).isEqualTo(3L);
        assertThat(verified.expiresAt()).isEqualTo(FIXED_NOW.plusSeconds(900));
        assertThat(verified.jti()).isEqualTo(rawClaims.getJWTID());
    }

    @Test
    void rejectsExpiredWrongSecretWrongAlgorithmAndTamperedTokens() throws Exception {
        String validToken = jwtService.issueAccessToken(10L, "ADMIN", 1L);

        JwtService futureVerifier = new JwtService(
                settings,
                Clock.fixed(FIXED_NOW.plusSeconds(901), ZoneOffset.UTC)
        );
        assertThatThrownBy(() -> futureVerifier.parseAndValidate(validToken))
                .isInstanceOf(UnauthorizedException.class);

        AuthSettings otherSecretSettings = new AuthSettings(
                "different-jwt-secret-key-minimum-32-bytes!",
                settings.refreshTokenPepper(),
                settings.corsAllowedOrigins(),
                settings.mobileAllowedOrigins(),
                false, 15, 7, 60, 10, 5, 900
        );
        JwtService wrongSecretService = new JwtService(otherSecretSettings, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> wrongSecretService.parseAndValidate(validToken))
                .isInstanceOf(UnauthorizedException.class);

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("10")
                .claim("uid", 10L)
                .claim("role", "ADMIN")
                .claim("ver", 1L)
                .expirationTime(Date.from(FIXED_NOW.plusSeconds(900)))
                .build();

        PlainJWT algNone = new PlainJWT(new PlainHeader(), claims);
        assertThatThrownBy(() -> jwtService.parseAndValidate(algNone.serialize()))
                .isInstanceOf(UnauthorizedException.class);

        SignedJWT hs384 = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS384).type(JOSEObjectType.JWT).build(),
                claims
        );
        hs384.sign(new MACSigner((SECRET + SECRET).getBytes(StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> jwtService.parseAndValidate(hs384.serialize()))
                .isInstanceOf(UnauthorizedException.class);

        assertThatThrownBy(() -> jwtService.parseAndValidate(validToken + "tamper"))
                .isInstanceOf(UnauthorizedException.class);

        // Token signed cleanly with real secret but missing required "ver" claim must be rejected
        JWTClaimsSet missingVerClaims = new JWTClaimsSet.Builder()
                .subject("10")
                .claim("uid", 10L)
                .claim("role", "ADMIN")
                .issueTime(Date.from(FIXED_NOW))
                .expirationTime(Date.from(FIXED_NOW.plusSeconds(900)))
                .jwtID("jti-no-ver")
                .build();
        SignedJWT missingVerJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                missingVerClaims
        );
        missingVerJwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> jwtService.parseAndValidate(missingVerJwt.serialize()))
                .isInstanceOf(UnauthorizedException.class);
    }
}
