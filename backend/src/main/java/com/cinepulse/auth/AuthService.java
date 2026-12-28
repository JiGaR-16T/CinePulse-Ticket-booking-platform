package com.cinepulse.auth;

import com.cinepulse.common.AuditService;
import com.cinepulse.common.AuthSettings;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.GoneException;
import com.cinepulse.common.PasswordResetEmailPort;
import com.cinepulse.common.RateLimiter;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.ServiceUnavailableException;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.common.UnauthorizedException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Types;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Core authentication workflows using primary ({@code cinepulse_app})
 * DataSource and Redis 7.
 */
@Service
@Profile("!foundation-smoke")
public class AuthService {

    private static final String REGISTER_SQL = """
            SELECT user_id, name, email, role_name, ticket_mode, created_at
            FROM public.fn_register_customer(?, ?, ?, ?)
            """;

    private static final String FIND_USER_BY_EMAIL_SQL = """
            SELECT u.id, u.name, u.email, u.password, u.ticket_mode, u.is_active, u.authz_version, r.name AS role_name
            FROM public.users u
            INNER JOIN public.roles r ON r.id = u.role_id
            WHERE u.email = LOWER(BTRIM(?))
            """;

    private static final String FIND_USER_SUMMARY_BY_ID_SQL = """
            SELECT u.id, u.name, u.email, u.ticket_mode, r.name AS role_name
            FROM public.users u
            INNER JOIN public.roles r ON r.id = u.role_id
            WHERE u.id = ?
            """;

    public record LoginBundle(
            String accessToken,
            String refreshToken,
            long expiresInSec,
            AuthDtos.UserSummaryDto user) {
    }

    private record UserAuthRow(
            long id,
            String name,
            String email,
            String passwordHash,
            TicketDeliveryMode ticketMode,
            boolean active,
            long authzVersion,
            String roleName) {
    }

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final AuthzCacheService authzCacheService;
    private final AuditService auditService;
    private final RateLimiter rateLimiter;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final AuthSettings authSettings;
    private final Environment environment;
    private final ObjectProvider<PasswordResetEmailPort> passwordResetEmailPortProvider;
    private final String dummyBcryptHash;

    public AuthService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            AuthzCacheService authzCacheService,
            AuditService auditService,
            RateLimiter rateLimiter,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            AuthSettings authSettings,
            Environment environment) {
        this(
                jdbcTemplate, passwordEncoder, jwtService, refreshTokenService,
                authzCacheService, auditService, rateLimiter, redisTemplateProvider,
                authSettings, environment, null
        );
    }

    @Autowired
    public AuthService(
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            AuthzCacheService authzCacheService,
            AuditService auditService,
            RateLimiter rateLimiter,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            AuthSettings authSettings,
            Environment environment,
            ObjectProvider<PasswordResetEmailPort> passwordResetEmailPortProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.authzCacheService = authzCacheService;
        this.auditService = auditService;
        this.rateLimiter = rateLimiter;
        this.redisTemplateProvider = redisTemplateProvider;
        this.authSettings = authSettings;
        this.environment = environment;
        this.passwordResetEmailPortProvider = passwordResetEmailPortProvider;
        this.dummyBcryptHash = passwordEncoder.encode("CinePulseTimingBalance#2026");
    }

    @Transactional
    public AuthDtos.RegisterResponse register(AuthDtos.RegisterRequest req) {
        String cleanPhone = (req.phone() == null || req.phone().isBlank()) ? null : req.phone().trim();
        String hash = passwordEncoder.encode(req.password());

        List<AuthDtos.RegisterResponse> rows = jdbcTemplate.query(
                REGISTER_SQL,
                new Object[] { req.name().trim(), req.email().trim().toLowerCase(Locale.ROOT), hash, cleanPhone },
                new int[] { Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR },
                (rs, rowNum) -> new AuthDtos.RegisterResponse(
                        rs.getLong("user_id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("role_name"),
                        TicketDeliveryMode.valueOf(rs.getString("ticket_mode"))));
        AuthDtos.RegisterResponse created = rows.getFirst();
        jdbcTemplate.update(
                """
                UPDATE public.users
                SET whatsapp_number = ?,
                    whatsapp_opt_in = TRUE,
                    whatsapp_opted_in_at = NOW(),
                    whatsapp_consent_source = 'REGISTRATION'
                WHERE id = ?
                """,
                req.whatsappNumber(),
                created.userId()
        );
        auditService.record(created.userId(), "USER_REGISTERED", "USER", created.userId(), Map.of("role", "USER"));
        return created;
    }

    public LoginBundle login(String email, String rawPassword, String clientIp, String channel) {
        rateLimiter.check("login", clientIp, authSettings.loginRateLimitPerMinute());

        List<UserAuthRow> rows = jdbcTemplate.query(
                FIND_USER_BY_EMAIL_SQL,
                (rs, rowNum) -> new UserAuthRow(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("password"),
                        TicketDeliveryMode.valueOf(rs.getString("ticket_mode")),
                        rs.getBoolean("is_active"),
                        rs.getLong("authz_version"),
                        rs.getString("role_name")),
                email);

        if (rows.isEmpty()) {
            // Execute equivalent BCrypt work so timing does not enumerate email existence
            passwordEncoder.matches(rawPassword, dummyBcryptHash);
            auditService.recordInNewTransaction(null, "LOGIN_FAILED", "USER", null, Map.of("reason", "unknown_email"));
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        UserAuthRow user = rows.getFirst();
        if (!passwordEncoder.matches(rawPassword, user.passwordHash())) {
            auditService.recordInNewTransaction(
                    user.id(), "LOGIN_FAILED", "USER", user.id(), Map.of("reason", "invalid_password"));
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }
        if (!user.active()) {
            auditService.recordInNewTransaction(
                    user.id(), "LOGIN_FAILED", "USER", user.id(), Map.of("reason", "account_deactivated"));
            throw new ForbiddenException("ACCOUNT_DEACTIVATED", "Account is deactivated");
        }

        String accessToken = jwtService.issueAccessToken(user.id(), user.roleName(), user.authzVersion());
        String refreshToken = refreshTokenService.issueToken(user.id());
        auditService.record(
                user.id(), "LOGIN_SUCCESS", "USER", user.id(), Map.of("channel", channel, "role", user.roleName()));

        long expiresSec = Duration.ofMinutes(authSettings.accessTokenMinutes()).toSeconds();
        return new LoginBundle(
                accessToken,
                refreshToken,
                expiresSec,
                new AuthDtos.UserSummaryDto(user.id(), user.name(), user.email(), user.roleName(), user.ticketMode()));
    }

    public LoginBundle refresh(String rawRefreshToken, String channel) {
        RefreshTokenService.RotatedSession rotated = refreshTokenService.rotateToken(rawRefreshToken);
        String accessToken = jwtService.issueAccessToken(
                rotated.userId(), rotated.role(), rotated.authzVersion());
        AuthDtos.UserSummaryDto summary = jdbcTemplate.query(
                FIND_USER_SUMMARY_BY_ID_SQL,
                (rs, rowNum) -> new AuthDtos.UserSummaryDto(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("role_name"),
                        TicketDeliveryMode.valueOf(rs.getString("ticket_mode"))),
                rotated.userId()).stream().findFirst()
                .orElseThrow(() -> new UnauthorizedException("INVALID_REFRESH_TOKEN", "User account no longer exists"));

        auditService.record(
                rotated.userId(),
                "TOKEN_REFRESH",
                "USER",
                rotated.userId(),
                Map.of("channel", channel, "role", rotated.role()));

        long expiresSec = Duration.ofMinutes(authSettings.accessTokenMinutes()).toSeconds();
        return new LoginBundle(accessToken, rotated.newRefreshToken(), expiresSec, summary);
    }

    @Transactional
    public void logout(String rawRefreshToken, boolean allSessions, String channel) {
        Long userId = refreshTokenService.revokeSingleToken(rawRefreshToken);
        if (userId != null) {
            if (allSessions) {
                jdbcTemplate.update(
                        "UPDATE public.users SET authz_version = authz_version + 1, updated_at = NOW() WHERE id = ?",
                        userId);
                auditService.record(
                        userId, "LOGOUT_ALL_SESSIONS", "USER", userId, Map.of("channel", channel));
                invalidateSessionsAfterCommit(userId);
            } else {
                auditService.record(userId, "LOGOUT", "USER", userId, Map.of("channel", channel));
            }
        }
    }

    public AuthDtos.ForgotPasswordResponse forgotPassword(AuthDtos.ForgotPasswordRequest req, String clientIp) {
        rateLimiter.check("forgot", clientIp, authSettings.forgotPasswordRateLimitPerMinute());

        String uniformMessage = "If an account exists for that email, password reset instructions have been issued";
        boolean isDev = environment.acceptsProfiles(Profiles.of("dev"));
        String devToken = null;

        List<UserAuthRow> rows = jdbcTemplate.query(
                FIND_USER_BY_EMAIL_SQL,
                (rs, rowNum) -> new UserAuthRow(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("password"),
                        TicketDeliveryMode.valueOf(rs.getString("ticket_mode")),
                        rs.getBoolean("is_active"),
                        rs.getLong("authz_version"),
                        rs.getString("role_name")),
                req.email());

        if (!rows.isEmpty() && rows.getFirst().active()) {
            UserAuthRow user = rows.getFirst();
            String rawResetToken = RefreshTokenService.generateOpaqueToken();
            String hash = RefreshTokenService.sha256Hex(rawResetToken);
            StringRedisTemplate redis = requireRedis();
            try {
                redis.opsForValue().set(
                        RedisKeys.passwordReset(hash),
                        String.valueOf(user.id()),
                        Duration.ofSeconds(authSettings.passwordResetTtlSeconds()));
            } catch (DataAccessException | io.lettuce.core.RedisException ex) {
                throw new ServiceUnavailableException("Token store temporarily unavailable");
            }
            auditService.record(
                    user.id(), "PASSWORD_RESET_REQUESTED", "USER", user.id(), Map.of("channel", "WEB"));
            PasswordResetEmailPort resetEmailPort = passwordResetEmailPortProvider != null
                    ? passwordResetEmailPortProvider.getIfAvailable()
                    : null;
            if (resetEmailPort != null) {
                resetEmailPort.sendPasswordResetEmail(
                        user.email(),
                        user.name(),
                        rawResetToken,
                        Math.max(1L, authSettings.passwordResetTtlSeconds() / 60L)
                );
            }
            if (isDev) {
                devToken = rawResetToken;
            }
        }

        return new AuthDtos.ForgotPasswordResponse(uniformMessage, devToken);
    }

    @Transactional
    public AuthDtos.ResetPasswordResponse resetPassword(AuthDtos.ResetPasswordRequest req) {
        StringRedisTemplate redis = requireRedis();
        String hash = RefreshTokenService.sha256Hex(req.token().trim());
        final String uidStr;
        try {
            uidStr = redis.opsForValue().getAndDelete(RedisKeys.passwordReset(hash));
        } catch (DataAccessException | io.lettuce.core.RedisException ex) {
            throw new ServiceUnavailableException("Token store temporarily unavailable");
        }
        if (uidStr == null) {
            throw new GoneException(
                    "INVALID_OR_EXPIRED_RESET_TOKEN",
                    "Invalid or expired password reset token");
        }

        long userId = Long.parseLong(uidStr);
        String newHash = passwordEncoder.encode(req.newPassword());
        int updated = jdbcTemplate.update(
                "UPDATE public.users SET password = ?, authz_version = authz_version + 1, updated_at = NOW() WHERE id = ?",
                newHash,
                userId);
        if (updated == 0) {
            throw new GoneException(
                    "INVALID_OR_EXPIRED_RESET_TOKEN",
                    "Invalid or expired password reset token");
        }

        auditService.record(userId, "PASSWORD_RESET_COMPLETED", "USER", userId, Map.of());
        invalidateSessionsAfterCommit(userId);
        return new AuthDtos.ResetPasswordResponse("Password has been reset successfully");
    }

    private void invalidateSessionsAfterCommit(long userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    authzCacheService.evict(userId);
                    refreshTokenService.revokeAllRefreshTokens(userId);
                }
            });
        } else {
            authzCacheService.evict(userId);
            refreshTokenService.revokeAllRefreshTokens(userId);
        }
    }

    private StringRedisTemplate requireRedis() {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            throw new ServiceUnavailableException("Token store temporarily unavailable");
        }
        return redis;
    }
}
