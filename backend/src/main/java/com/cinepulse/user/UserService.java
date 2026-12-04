package com.cinepulse.user;

import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.common.SessionInvalidationPort;
import com.cinepulse.common.TicketDeliveryMode;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Customer profile, password change, and administrative user listing/status operations using the
 * primary ({@code cinepulse_app}) DataSource cleanly within Group C column grants.
 */
@Service
@Profile("!foundation-smoke")
public class UserService {

    public static final String PROFILE_CONSENT_SOURCE = "PROFILE_SETTINGS";
    private static final Pattern STRICT_E164 = Pattern.compile("^\\+[1-9]\\d{7,14}$");

    private static final String PROFILE_SELECT_SQL = """
            SELECT u.id, u.name, u.email, u.phone, u.whatsapp_number, u.whatsapp_opt_in,
                   u.whatsapp_opted_in_at, r.name AS role_name, u.ticket_mode, u.fb_preference, u.created_at
            FROM public.users u
            INNER JOIN public.roles r ON r.id = u.role_id
            WHERE u.id = ?
            """;

    private static final String ADMIN_USER_STATUS_SQL = """
            SELECT u.id, u.email, r.name AS role_name, u.is_active, u.authz_version, u.updated_at
            FROM public.users u
            INNER JOIN public.roles r ON r.id = u.role_id
            WHERE u.id = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final SessionInvalidationPort sessionInvalidationPort;

    public UserService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            SessionInvalidationPort sessionInvalidationPort
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.sessionInvalidationPort = sessionInvalidationPort;
    }

    public UserDtos.UserProfileDto getProfile(long userId) {
        return jdbcTemplate.query(
                PROFILE_SELECT_SQL,
                (rs, rowNum) -> {
                    Timestamp optTs = rs.getTimestamp("whatsapp_opted_in_at");
                    Timestamp createdTs = rs.getTimestamp("created_at");
                    return new UserDtos.UserProfileDto(
                            rs.getLong("id"),
                            rs.getString("name"),
                            rs.getString("email"),
                            rs.getString("phone"),
                            maskWhatsappNumber(rs.getString("whatsapp_number")),
                            rs.getBoolean("whatsapp_opt_in"),
                            optTs != null ? optTs.toInstant() : null,
                            rs.getString("role_name"),
                            TicketDeliveryMode.valueOf(rs.getString("ticket_mode")),
                            rs.getBoolean("fb_preference"),
                            createdTs != null ? createdTs.toInstant() : null
                    );
                },
                userId
        ).stream().findFirst().orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User not found"));
    }

    @Transactional
    public UserDtos.UserProfileDto updateProfile(long userId, UserDtos.UpdateProfileRequest req) {
        String cleanPhone = trimToNull(req.phone());
        String cleanWhatsapp = trimToNull(req.whatsappNumber());
        boolean optIn = Boolean.TRUE.equals(req.whatsappOptIn());

        if (optIn) {
            if (cleanWhatsapp == null || !STRICT_E164.matcher(cleanWhatsapp).matches()) {
                throw new BadRequestException(
                        "INVALID_WHATSAPP_NUMBER",
                        "A valid E.164 WhatsApp number (e.g. +919876543210) is required when opting in"
                );
            }
            jdbcTemplate.update(
                    """
                    UPDATE public.users
                    SET name = ?,
                        phone = ?,
                        whatsapp_number = ?,
                        whatsapp_opt_in = TRUE,
                        whatsapp_opted_in_at = COALESCE(whatsapp_opted_in_at, NOW()),
                        whatsapp_consent_source = ?,
                        ticket_mode = ?,
                        fb_preference = ?,
                        updated_at = NOW()
                    WHERE id = ?
                    """,
                    new Object[]{
                            req.name().trim(),
                            cleanPhone,
                            cleanWhatsapp,
                            PROFILE_CONSENT_SOURCE,
                            req.ticketMode().name(),
                            Boolean.TRUE.equals(req.fbPreference()),
                            userId
                    },
                    new int[]{
                            Types.VARCHAR,
                            Types.VARCHAR,
                            Types.VARCHAR,
                            Types.VARCHAR,
                            Types.VARCHAR,
                            Types.BOOLEAN,
                            Types.BIGINT
                    }
            );
        } else {
            jdbcTemplate.update(
                    """
                    UPDATE public.users
                    SET name = ?,
                        phone = ?,
                        whatsapp_number = COALESCE(?, whatsapp_number),
                        whatsapp_opt_in = FALSE,
                        ticket_mode = ?,
                        fb_preference = ?,
                        updated_at = NOW()
                    WHERE id = ?
                    """,
                    new Object[]{
                            req.name().trim(),
                            cleanPhone,
                            cleanWhatsapp,
                            req.ticketMode().name(),
                            Boolean.TRUE.equals(req.fbPreference()),
                            userId
                    },
                    new int[]{
                            Types.VARCHAR,
                            Types.VARCHAR,
                            Types.VARCHAR,
                            Types.VARCHAR,
                            Types.BOOLEAN,
                            Types.BIGINT
                    }
            );
        }

        auditService.record(
                userId,
                "USER_PROFILE_UPDATED",
                "USER",
                userId,
                Map.of("ticketMode", req.ticketMode().name(), "whatsappOptIn", optIn)
        );
        return getProfile(userId);
    }

    @Transactional
    public void changePassword(long userId, UserDtos.ChangePasswordRequest req) {
        String existingHash = jdbcTemplate.query(
                "SELECT password FROM public.users WHERE id = ?",
                (rs, rowNum) -> rs.getString("password"),
                userId
        ).stream().findFirst().orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User not found"));

        if (!passwordEncoder.matches(req.currentPassword(), existingHash)) {
            throw new BadRequestException("INVALID_CURRENT_PASSWORD", "Current password is incorrect");
        }

        String newHash = passwordEncoder.encode(req.newPassword());
        jdbcTemplate.update(
                "UPDATE public.users SET password = ?, authz_version = authz_version + 1, updated_at = NOW() WHERE id = ?",
                newHash,
                userId
        );
        auditService.record(userId, "PASSWORD_CHANGED", "USER", userId, Map.of());
        invalidateSessionsAfterCommit(userId);
    }

    public PageResponse<UserDtos.AdminUserSummaryDto> listUsers(
            String search,
            String role,
            Boolean isActive,
            int page,
            int size
    ) {
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "page must be greater than or equal to 0");
        }
        if (size < 1 || size > 50) {
            throw new BadRequestException("INVALID_PAGINATION", "size must be between 1 and 50");
        }
        int safePage = page;
        int safeSize = size;

        StringBuilder where = new StringBuilder(" WHERE 1 = 1 ");
        List<Object> params = new ArrayList<>();
        if (StringUtils.hasText(search)) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            where.append(" AND (LOWER(u.name) LIKE ? OR LOWER(u.email) LIKE ?) ");
            params.add(like);
            params.add(like);
        }
        if (StringUtils.hasText(role)) {
            where.append(" AND r.name = ? ");
            params.add(role.trim().toUpperCase(Locale.ROOT));
        }
        if (isActive != null) {
            where.append(" AND u.is_active = ? ");
            params.add(isActive);
        }

        String countSql = "SELECT COUNT(*) FROM public.users u INNER JOIN public.roles r ON r.id = u.role_id " + where;
        Long totalElements = jdbcTemplate.queryForObject(countSql, Long.class, params.toArray());
        long total = totalElements == null ? 0L : totalElements;

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(safeSize);
        pageParams.add((long) safePage * safeSize);

        String listSql = """
                SELECT u.id, u.name, u.email, u.phone, r.name AS role_name, u.is_active,
                       u.authz_version, u.ticket_mode, u.whatsapp_opt_in, u.created_at, u.updated_at
                FROM public.users u
                INNER JOIN public.roles r ON r.id = u.role_id
                """ + where + " ORDER BY u.id ASC LIMIT ? OFFSET ?";

        List<UserDtos.AdminUserSummaryDto> content = jdbcTemplate.query(
                listSql,
                (rs, rowNum) -> {
                    Timestamp cTs = rs.getTimestamp("created_at");
                    Timestamp uTs = rs.getTimestamp("updated_at");
                    return new UserDtos.AdminUserSummaryDto(
                            rs.getLong("id"),
                            rs.getString("name"),
                            rs.getString("email"),
                            rs.getString("phone"),
                            rs.getString("role_name"),
                            rs.getBoolean("is_active"),
                            rs.getLong("authz_version"),
                            TicketDeliveryMode.valueOf(rs.getString("ticket_mode")),
                            rs.getBoolean("whatsapp_opt_in"),
                            cTs != null ? cTs.toInstant() : Instant.EPOCH,
                            uTs != null ? uTs.toInstant() : Instant.EPOCH
                    );
                },
                pageParams.toArray()
        );

        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);
        boolean last = totalPages == 0 || (safePage + 1 >= totalPages);
        return new PageResponse<>(content, safePage, safeSize, total, totalPages, last);
    }

    @Transactional
    public UserDtos.UserStatusResponse updateUserStatus(long actorAdminId, long targetUserId, boolean isActive) {
        if (actorAdminId == targetUserId) {
            throw new BadRequestException(
                    "SELF_STATUS_CHANGE_DENIED",
                    "Administrators cannot modify their own active status"
            );
        }

        int updated = jdbcTemplate.update(
                "UPDATE public.users SET is_active = ?, authz_version = authz_version + 1, updated_at = NOW() WHERE id = ?",
                isActive,
                targetUserId
        );
        if (updated == 0) {
            throw new NotFoundException("USER_NOT_FOUND", "Target user not found");
        }

        auditService.record(
                actorAdminId,
                "ADMIN_USER_STATUS_CHANGE",
                "USER",
                targetUserId,
                Map.of("isActive", isActive)
        );
        invalidateSessionsAfterCommit(targetUserId);

        return jdbcTemplate.query(
                ADMIN_USER_STATUS_SQL,
                (rs, rowNum) -> new UserDtos.UserStatusResponse(
                        rs.getLong("id"),
                        rs.getString("email"),
                        rs.getString("role_name"),
                        rs.getBoolean("is_active"),
                        rs.getLong("authz_version"),
                        rs.getTimestamp("updated_at").toInstant()
                ),
                targetUserId
        ).getFirst();
    }

    public static String maskWhatsappNumber(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        int len = trimmed.length();
        if (len <= 4) {
            return "****";
        }
        String suffix = trimmed.substring(len - 4);
        int prefixLen = trimmed.startsWith("+") ? Math.min(3, len - 4) : Math.min(2, len - 4);
        String prefix = trimmed.substring(0, prefixLen);
        int maskedCount = Math.max(1, len - prefixLen - 4);
        return prefix + "*".repeat(maskedCount) + suffix;
    }

    private void invalidateSessionsAfterCommit(long userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sessionInvalidationPort.evictAuthzCache(userId);
                    sessionInvalidationPort.revokeAllRefreshTokens(userId);
                }
            });
        } else {
            sessionInvalidationPort.evictAuthzCache(userId);
            sessionInvalidationPort.revokeAllRefreshTokens(userId);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
