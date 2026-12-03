package com.cinepulse;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("foundation-smoke")
class DependencyCompatibilityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    record SamplePayload(Instant createdAt, BigDecimal amount) {
    }

    @Test
    void actuatorHealthReturnsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void jackson3RoundTripsInstantAndBigDecimal() {
        Instant now = Instant.parse("2026-12-03T17:00:00Z");
        BigDecimal price = new BigDecimal("249.50");
        SamplePayload original = new SamplePayload(now, price);

        String json = jsonMapper.writeValueAsString(original);
        SamplePayload decoded = jsonMapper.readValue(json, SamplePayload.class);

        assertThat(decoded.createdAt()).isEqualTo(now);
        assertThat(decoded.amount()).isEqualByComparingTo(price);
    }

    @Test
    void nimbusJoseAndSpringSecurityJwtDecoderCooperate() throws Exception {
        byte[] secretBytes = "cinepulse-foundation-smoke-hs256-key-256bits!".getBytes(StandardCharsets.UTF_8);
        SecretKey secretKey = new SecretKeySpec(secretBytes, "HmacSHA256");

        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusSeconds(900);
        JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                .subject("aarav@cinepulse.local")
                .claim("uid", 42L)
                .claim("role", "USER")
                .claim("ver", 1L)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiresAt))
                .build();

        SignedJWT signedJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                claimsSet
        );
        signedJwt.sign(new MACSigner(secretBytes));
        String token = signedJwt.serialize();

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getSubject()).isEqualTo("aarav@cinepulse.local");
        assertThat(jwt.<Long>getClaim("uid")).isEqualTo(42L);
        assertThat(jwt.<String>getClaim("role")).isEqualTo("USER");
        assertThat(jwt.<Long>getClaim("ver")).isEqualTo(1L);
    }
}
