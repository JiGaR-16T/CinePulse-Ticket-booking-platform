package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@Profile("!foundation-smoke")
public class PushTokenService {

    private static final String UPSERT_SQL = """
            INSERT INTO public.device_push_tokens (user_id, platform, token, is_active, created_at, last_seen_at)
            VALUES (?, ?, ?, TRUE, NOW(), NOW())
            ON CONFLICT (token) DO UPDATE
            SET user_id = EXCLUDED.user_id,
                platform = EXCLUDED.platform,
                is_active = TRUE,
                last_seen_at = NOW()
            RETURNING id, platform, is_active, last_seen_at
            """;

    private static final String DEACTIVATE_BY_USER_AND_TOKEN_SQL = """
            UPDATE public.device_push_tokens
            SET is_active = FALSE,
                last_seen_at = NOW()
            WHERE user_id = ?
              AND token = ?
            """;

    private static final String DEACTIVATE_BY_USER_SQL = """
            UPDATE public.device_push_tokens
            SET is_active = FALSE,
                last_seen_at = NOW()
            WHERE user_id = ?
              AND is_active = TRUE
            """;

    private static final String ACTIVE_TOKENS_SQL = """
            SELECT token
            FROM public.device_push_tokens
            WHERE user_id = ?
              AND is_active = TRUE
            ORDER BY last_seen_at DESC
            """;

    private static final String DEACTIVATE_TOKEN_SQL = """
            UPDATE public.device_push_tokens
            SET is_active = FALSE,
                last_seen_at = NOW()
            WHERE token = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AuditService auditService;

    public PushTokenService(JdbcTemplate jdbcTemplate, AuditService auditService) {
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
    }

    @Transactional
    public PushDtos.PushTokenResponse registerToken(long userId, String platform, String token) {
        String normalizedPlatform = platform.trim().toUpperCase(Locale.ROOT);
        String cleanToken = token.trim();
        PushDtos.PushTokenResponse response = jdbcTemplate.queryForObject(
                UPSERT_SQL,
                (rs, rowNum) -> new PushDtos.PushTokenResponse(
                        rs.getLong("id"),
                        rs.getString("platform"),
                        rs.getBoolean("is_active"),
                        toInstant(rs.getTimestamp("last_seen_at"))
                ),
                userId,
                normalizedPlatform,
                cleanToken
        );
        auditService.record(
                userId,
                "PUSH_TOKEN_REGISTERED",
                "DEVICE_PUSH_TOKEN",
                response != null ? response.id() : null,
                Map.of("platform", normalizedPlatform)
        );
        return response;
    }

    @Transactional
    public void deactivateToken(long userId, String token) {
        if (token != null && !token.isBlank()) {
            jdbcTemplate.update(DEACTIVATE_BY_USER_AND_TOKEN_SQL, userId, token.trim());
        } else {
            jdbcTemplate.update(DEACTIVATE_BY_USER_SQL, userId);
        }
    }

    @Transactional(readOnly = true)
    public List<String> findActiveTokensForUser(long userId) {
        return jdbcTemplate.queryForList(ACTIVE_TOKENS_SQL, String.class, userId);
    }

    @Transactional
    public void markTokenInactive(String token) {
        if (token != null && !token.isBlank()) {
            jdbcTemplate.update(DEACTIVATE_TOKEN_SQL, token.trim());
        }
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
