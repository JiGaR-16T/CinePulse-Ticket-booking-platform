package com.cinepulse.user;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.SessionInvalidationPort;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.sql.Types;
import java.util.Locale;

/**
 * Isolated service invoking PostgreSQL {@code SECURITY DEFINER} {@code fn_admin_change_user_role}
 * strictly through the dedicated {@code cinepulse_role_manager} DataSource/JdbcTemplate.
 * Notice {@code AdminRoleService} is the ONLY class permitted by ArchUnit to inject {@code roleManagerJdbcTemplate}.
 */
@Service
@Profile("!foundation-smoke")
public class AdminRoleService {

    private static final String CHANGE_ROLE_SQL = """
            SELECT updated_user_id, previous_role, new_role, authz_version, updated_at
            FROM public.fn_admin_change_user_role(?, ?, ?, ?)
            """;

    private record PgRoleResult(
            long userId,
            String previousRole,
            String newRole,
            long authzVersion,
            java.time.Instant updatedAt
    ) {
    }

    private final JdbcTemplate roleManagerJdbcTemplate;
    private final JdbcTemplate primaryJdbcTemplate;
    private final SessionInvalidationPort sessionInvalidationPort;

    public AdminRoleService(
            @Qualifier("roleManagerJdbcTemplate") JdbcTemplate roleManagerJdbcTemplate,
            JdbcTemplate primaryJdbcTemplate,
            SessionInvalidationPort sessionInvalidationPort
    ) {
        this.roleManagerJdbcTemplate = roleManagerJdbcTemplate;
        this.primaryJdbcTemplate = primaryJdbcTemplate;
        this.sessionInvalidationPort = sessionInvalidationPort;
    }

    public UserDtos.UserRoleChangeResponse changeUserRole(
            long actorAdminId,
            long targetUserId,
            UserDtos.ChangeUserRoleRequest req
    ) {
        if (actorAdminId == targetUserId) {
            throw new BadRequestException(
                    "SELF_ROLE_CHANGE_DENIED",
                    "Administrators cannot modify their own role"
            );
        }
        String normalizedRole = req.roleName().trim().toUpperCase(Locale.ROOT);
        if (!"USER".equals(normalizedRole) && !"ADMIN".equals(normalizedRole)) {
            throw new BadRequestException("INVALID_ROLE", "Role must be USER or ADMIN");
        }
        String reason = (req.reason() == null || req.reason().isBlank()) ? null : req.reason().trim();

        PgRoleResult result;
        try {
            result = roleManagerJdbcTemplate.query(
                    CHANGE_ROLE_SQL,
                    new Object[]{actorAdminId, targetUserId, normalizedRole, reason},
                    new int[]{Types.BIGINT, Types.BIGINT, Types.VARCHAR, Types.VARCHAR},
                    (rs, rowNum) -> new PgRoleResult(
                            rs.getLong("updated_user_id"),
                            rs.getString("previous_role"),
                            rs.getString("new_role"),
                            rs.getLong("authz_version"),
                            rs.getTimestamp("updated_at").toInstant()
                    )
            ).getFirst();
        } catch (DataAccessException ex) {
            throw translateRoleFunctionException(ex);
        }

        // PostgreSQL autocommitted fn_admin_change_user_role; evict cache and purge refresh family immediately.
        sessionInvalidationPort.evictAuthzCache(targetUserId);
        sessionInvalidationPort.revokeAllRefreshTokens(targetUserId);

        String email = primaryJdbcTemplate.queryForObject(
                "SELECT email FROM public.users WHERE id = ?",
                String.class,
                result.userId()
        );

        return new UserDtos.UserRoleChangeResponse(
                result.userId(),
                email,
                result.previousRole(),
                result.newRole(),
                result.authzVersion(),
                result.updatedAt()
        );
    }

    private static RuntimeException translateRoleFunctionException(DataAccessException ex) {
        SQLException sqlEx = findSqlException(ex);
        if (sqlEx != null && "P0001".equals(sqlEx.getSQLState()) && sqlEx.getMessage() != null) {
            String msg = sqlEx.getMessage();
            if (msg.contains("Not found: target user")) {
                return new NotFoundException("USER_NOT_FOUND", "Target user not found");
            }
            if (msg.contains("cannot modify their own role") || msg.contains("Validation error")) {
                return new BadRequestException("INVALID_ROLE_REQUEST", "Invalid role change request");
            }
            if (msg.contains("is not an active ADMIN") || msg.contains("Authorization violation")) {
                return new ConflictException(
                        "ADMIN_ROLE_CONFLICT",
                        "Actor administrator is no longer an active ADMIN"
                );
            }
        }
        return ex;
    }

    private static SQLException findSqlException(Throwable root) {
        Throwable current = root;
        while (current != null) {
            if (current instanceof SQLException sqlEx) {
                return sqlEx;
            }
            current = current.getCause();
        }
        return null;
    }
}
