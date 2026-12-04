package com.cinepulse.auth;

import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.UnauthorizedException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and cryptographically verifies short-lived HS256 JWT access tokens via Nimbus JOSE JWT.
 */
@Service
public class JwtService {

    public record VerifiedClaims(long uid, String role, long authzVersion, Instant expiresAt, String jti) {
    }

    private final AuthSettings authSettings;
    private final Clock clock;

    public JwtService(AuthSettings authSettings, Clock clock) {
        this.authSettings = authSettings;
        this.clock = clock;
    }

    public String issueAccessToken(long userId, String role, long authzVersion) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(Duration.ofMinutes(authSettings.accessTokenMinutes()));
        byte[] secretBytes = secretBytes();

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(String.valueOf(userId))
                .claim("uid", userId)
                .claim("role", role)
                .claim("ver", authzVersion)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UUID.randomUUID().toString())
                .build();

        try {
            SignedJWT signedJwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                    claims
            );
            signedJwt.sign(new MACSigner(secretBytes));
            return signedJwt.serialize();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Failed to sign access token", ex);
        }
    }

    public VerifiedClaims parseAndValidate(String rawToken) {
        try {
            SignedJWT jwt = SignedJWT.parse(rawToken);
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())) {
                throw new UnauthorizedException("INVALID_TOKEN", "Invalid JWT algorithm");
            }
            if (!jwt.verify(new MACVerifier(secretBytes()))) {
                throw new UnauthorizedException("INVALID_TOKEN", "Invalid JWT signature");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date exp = claims.getExpirationTime();
            Instant now = clock.instant();
            if (exp == null || !exp.toInstant().isAfter(now)) {
                throw new UnauthorizedException("TOKEN_EXPIRED", "Access token has expired");
            }
            Number uidNum = claims.getLongClaim("uid");
            Number verNum = claims.getLongClaim("ver");
            String sub = claims.getSubject();
            String role = claims.getStringClaim("role");
            String jti = claims.getJWTID();
            if (uidNum == null || verNum == null || sub == null || !sub.equals(String.valueOf(uidNum.longValue()))) {
                throw new UnauthorizedException("INVALID_TOKEN", "Malformed JWT claims");
            }
            return new VerifiedClaims(
                    uidNum.longValue(),
                    role,
                    verNum.longValue(),
                    exp.toInstant(),
                    jti
            );
        } catch (UnauthorizedException ex) {
            throw ex;
        } catch (ParseException | JOSEException ex) {
            throw new UnauthorizedException("INVALID_TOKEN", "Invalid or malformed access token");
        }
    }

    private byte[] secretBytes() {
        String secret = authSettings.jwtSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must contain at least 32 bytes");
        }
        return secret.getBytes(StandardCharsets.UTF_8);
    }
}
