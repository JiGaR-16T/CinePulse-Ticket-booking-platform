package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CredentialsIT extends AbstractDevSeedIT {

    private static final Pattern BCRYPT_COST12 = Pattern.compile("^\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}$");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void demoLoginsWorkThroughRealWebLoginWithCost12BcryptAndStrictWhatsappOptOut() throws Exception {
        // Verify stored hashes & WhatsApp opt-out defaults directly in PostgreSQL
        for (String email : new String[]{"admin@cinepulse.local", "aarav@cinepulse.local"}) {
            var row = DEV_APP_JDBC.queryForMap(
                    """
                    SELECT password, whatsapp_opt_in, whatsapp_number, whatsapp_opted_in_at, whatsapp_consent_source
                    FROM public.users
                    WHERE email = ?
                    """,
                    email
            );
            String hash = (String) row.get("password");
            assertThat(BCRYPT_COST12.matcher(hash).matches()).isTrue();
            String rawPw = email.startsWith("admin") ? "Admin@12345" : "User@12345";
            assertThat(passwordEncoder.matches(rawPw, hash)).isTrue();
            assertThat(row.get("whatsapp_opt_in")).isEqualTo(Boolean.FALSE);
            assertThat(row.get("whatsapp_number")).isNull();
            assertThat(row.get("whatsapp_opted_in_at")).isNull();
            assertThat(row.get("whatsapp_consent_source")).isNull();
        }

        // Admin login succeeds on web login with ROLE_ADMIN + HttpOnly refresh cookie
        mockMvc.perform(post("/api/v1/users/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@cinepulse.local\",\"password\":\"Admin@12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(cookie().exists("cinepulse_refresh"))
                .andExpect(cookie().httpOnly("cinepulse_refresh", true));

        // Aarav customer login succeeds
        mockMvc.perform(post("/api/v1/users/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"aarav@cinepulse.local\",\"password\":\"User@12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.user.email").value("aarav@cinepulse.local"));

        // Wrong password rejected -> 401
        mockMvc.perform(post("/api/v1/users/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"aarav@cinepulse.local\",\"password\":\"Wrong@9999\"}"))
                .andExpect(status().isUnauthorized());
    }
}
