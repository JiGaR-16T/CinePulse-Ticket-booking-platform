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

    public record ActivePushTarget(long id, String platform, String token, String deviceIdentifier) {
    }

    private static final String UPSERT_SQL = """
            INSERT INTO public.device_push_tokens (
                user_id, platform, token, device_identifier, is_active, created_at, updated_at, last_seen_at
            )
            VALUES (?, ?, ?, ?, TRUE, NOW(), NOW(), NOW())
            ON CONFLICT (token) DO UPDATE
            SET user_id = EXCLUDED.user_id,
                platform = EXCLUDED.platform,
                device_identifier = COALESCE(EXCLUDED.device_identifier, public.device_push_tokens.device_identifier),
                is_active = TRUE,
                updated_at = NOW(),
                last_seen_at = NOW()
            RETURNING id, platform, device_identifier, is_active, created_at, last_seen_at, token
            """;

    private static final String LIST_USER_DEVICES_SQL = """
            SELECT id, platform, device_identifier, is_active, created_at, last_seen_at, token
            FROM public.device_push_tokens
            WHERE user_id = ?
              AND is_active = TRUE
            ORDER BY last_seen_at DESC
            """;

    private static final String DEACTIVATE_BY_USER_AND_TOKEN_SQL = """
            UPDATE public.device_push_tokens
            SET is_active = FALSE,
                updated_at = NOW(),
                last_seen_at = NOW()
            WHERE user_id = ?
              AND token = ?
            """;

    private static final String DEACTIVATE_BY_USER_AND_DEVICE_SQL = """
            UPDATE public.device_push_tokens
            SET is_active = FALSE,
                updated_at = NOW(),
                last_seen_at = NOW()
            WHERE user_id = ?
              AND device_identifier = ?
            """;

    private static final String DEACTIVATE_BY_USER_SQL = """
            UPDATE public.device_push_tokens
            SET is_active = FALSE,
                updated_at = NOW(),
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

    private static final String ACTIVE_TARGETS_SQL = """
            SELECT id, platform, token, device_identifier
            FROM public.device_push_tokens
            WHERE user_id = ?
              AND is_active = TRUE
            ORDER BY last_seen_at DESC
            """;

    private static final String DEACTIVATE_TOKEN_SQL = """
            UPDATE public.device_push_tokens
            SET is_active = FALSE,
                updated_at = NOW(),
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
        return registerToken(userId, platform, token, null);
    }

    @Transactional
    public PushDtos.PushTokenResponse registerToken(
            long userId,
            String platform,
            String token,
            String deviceIdentifier
    ) {
        String normalizedPlatform = platform.trim().toUpperCase(Locale.ROOT);
        String cleanToken = token.trim();
        String cleanDeviceId = sanitizeDeviceIdentifier(deviceIdentifier);
        PushDtos.PushTokenResponse response = jdbcTemplate.queryForObject(
                UPSERT_SQL,
                (rs, rowNum) -> new PushDtos.PushTokenResponse(
                        rs.getLong("id"),
                        rs.getString("platform"),
                        rs.getString("device_identifier"),
                        rs.getBoolean("is_active"),
                        toInstant(rs.getTimestamp("created_at")),
                        toInstant(rs.getTimestamp("last_seen_at")),
                        maskToken(rs.getString("token"))
                ),
                userId,
                normalizedPlatform,
                cleanToken,
                cleanDeviceId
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

    @Transactional(readOnly = true)
    public List<PushDtos.PushTokenResponse> listUserDevices(long userId) {
        return jdbcTemplate.query(
                LIST_USER_DEVICES_SQL,
                (rs, rowNum) -> new PushDtos.PushTokenResponse(
                        rs.getLong("id"),
                        rs.getString("platform"),
                        rs.getString("device_identifier"),
                        rs.getBoolean("is_active"),
                        toInstant(rs.getTimestamp("created_at")),
                        toInstant(rs.getTimestamp("last_seen_at")),
                        maskToken(rs.getString("token"))
                ),
                userId
        );
    }

    @Transactional
    public void deactivateToken(long userId, String token) {
        deactivateToken(userId, token, null);
    }

    @Transactional
    public void deactivateToken(long userId, String token, String deviceIdentifier) {
        if (token != null && !token.isBlank()) {
            jdbcTemplate.update(DEACTIVATE_BY_USER_AND_TOKEN_SQL, userId, token.trim());
        } else if (deviceIdentifier != null && !deviceIdentifier.isBlank()) {
            jdbcTemplate.update(DEACTIVATE_BY_USER_AND_DEVICE_SQL, userId, sanitizeDeviceIdentifier(deviceIdentifier));
        } else {
            jdbcTemplate.update(DEACTIVATE_BY_USER_SQL, userId);
        }
    }

    @Transactional(readOnly = true)
    public List<String> findActiveTokensForUser(long userId) {
        return jdbcTemplate.queryForList(ACTIVE_TOKENS_SQL, String.class, userId);
    }

    @Transactional(readOnly = true)
    public List<ActivePushTarget> findActiveTargetsForUser(long userId) {
        return jdbcTemplate.query(
                ACTIVE_TARGETS_SQL,
                (rs, rowNum) -> new ActivePushTarget(
                        rs.getLong("id"),
                        rs.getString("platform"),
                        rs.getString("token"),
                        rs.getString("device_identifier")
                ),
                userId
        );
    }

    @Transactional
    public void markTokenInactive(String token) {
        if (token != null && !token.isBlank()) {
            jdbcTemplate.update(DEACTIVATE_TOKEN_SQL, token.trim());
        }
    }

    static String maskToken(String token) {
        if (token == null || token.isBlank()) {
            return "";
        }
        String trimmed = token.trim();
        if (trimmed.length() <= 8) {
            return "***";
        }
        return "***" + trimmed.substring(trimmed.length() - 6);
    }

    private static String sanitizeDeviceIdentifier(String deviceIdentifier) {
        if (deviceIdentifier == null || deviceIdentifier.isBlank()) {
            return null;
        }
        String cleaned = deviceIdentifier.trim().replaceAll("[^a-zA-Z0-9._:-]", "");
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > 128 ? cleaned.substring(0, 128) : cleaned;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
