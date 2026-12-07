package com.cinepulse.notification;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.notification.NotificationDtos.MarkReadResponse;
import com.cinepulse.notification.NotificationDtos.NotificationDto;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Customer notification query and in-app read-acknowledgement service.
 */
@Service
@Profile("!foundation-smoke")
public class NotificationService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._\\-+/=]+");
    private static final Pattern RAW_E164_PATTERN = Pattern.compile("\\+[1-9]\\d{7,14}");

    private static final String BASE_WHERE = " FROM public.notifications n WHERE n.user_id = ?";
    private static final String COUNT_PREFIX = "SELECT COUNT(*)" + BASE_WHERE;
    private static final String SELECT_PREFIX = """
            SELECT n.id, n.booking_id, n.event_type, n.channel, n.delivery_mode, n.status,
                   n.rendered_message, n.in_app_read, n.created_at, n.sent_at, n.delivered_at,
                   n.failure_reason
            """ + BASE_WHERE;

    private static final String LOCK_FOR_READ_SQL = """
            SELECT id, user_id, channel, in_app_read
            FROM public.notifications
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String MARK_READ_SQL = """
            UPDATE public.notifications
            SET in_app_read = TRUE,
                updated_at = NOW()
            WHERE id = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate readOnlyTx;
    private final TransactionTemplate writeTx;

    public NotificationService(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);

        this.writeTx = new TransactionTemplate(transactionManager);
        this.writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public PageResponse<NotificationDto> listMyNotifications(
            long userId,
            Long bookingId,
            String channelParam,
            int page,
            int size
    ) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException(
                    "INVALID_PAGINATION",
                    "page must be >= 0 and size must be between 1 and " + MAX_PAGE_SIZE
            );
        }
        NotificationChannel channel = parseChannelOptional(channelParam);

        return readOnlyTx.execute(txStatus -> {
            StringBuilder filter = new StringBuilder();
            List<Object> params = new ArrayList<>();
            params.add(userId);

            if (bookingId != null) {
                filter.append(" AND n.booking_id = ?");
                params.add(bookingId);
            }
            if (channel != null) {
                filter.append(" AND n.channel = ?");
                params.add(channel.name());
            }

            Long total = jdbcTemplate.queryForObject(
                    COUNT_PREFIX + filter,
                    Long.class,
                    params.toArray()
            );
            long totalElements = total == null ? 0L : total;
            if (totalElements == 0) {
                return new PageResponse<>(List.of(), page, size, 0L, 0, true);
            }

            List<Object> pageParams = new ArrayList<>(params);
            pageParams.add(size);
            pageParams.add((long) page * size);

            List<NotificationDto> content = jdbcTemplate.query(
                    SELECT_PREFIX + filter + " ORDER BY n.created_at DESC, n.id DESC LIMIT ? OFFSET ?",
                    (rs, rowNum) -> {
                        Timestamp sentTs = rs.getTimestamp("sent_at");
                        Timestamp deliveredTs = rs.getTimestamp("delivered_at");
                        return new NotificationDto(
                                rs.getLong("id"),
                                rs.getObject("booking_id", Long.class),
                                NotificationEventType.valueOf(rs.getString("event_type")),
                                NotificationChannel.valueOf(rs.getString("channel")),
                                WhatsAppMode.valueOf(rs.getString("delivery_mode")),
                                NotificationStatus.valueOf(rs.getString("status")),
                                rs.getString("rendered_message"),
                                rs.getBoolean("in_app_read"),
                                rs.getTimestamp("created_at").toInstant(),
                                sentTs == null ? null : sentTs.toInstant(),
                                deliveredTs == null ? null : deliveredTs.toInstant(),
                                sanitizeFailureReason(rs.getString("failure_reason"))
                        );
                    },
                    pageParams.toArray()
            );

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(content, page, size, totalElements, totalPages, isLast);
        });
    }

    public MarkReadResponse markInAppRead(long userId, long notificationId) {
        return writeTx.execute(txStatus -> {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(LOCK_FOR_READ_SQL, notificationId);
            if (rows.isEmpty()) {
                throw new NotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found");
            }
            Map<String, Object> row = rows.getFirst();
            long ownerId = ((Number) row.get("user_id")).longValue();
            if (ownerId != userId) {
                throw new ForbiddenException("NOTIFICATION_ACCESS_DENIED", "You do not own this notification");
            }

            NotificationChannel channel = NotificationChannel.valueOf((String) row.get("channel"));
            if (channel != NotificationChannel.IN_APP) {
                throw new BadRequestException(
                        "NOTIFICATION_CHANNEL_NOT_READABLE",
                        "Only IN_APP notifications can be marked as read"
                );
            }

            boolean alreadyRead = Boolean.TRUE.equals(row.get("in_app_read"));
            if (!alreadyRead) {
                jdbcTemplate.update(MARK_READ_SQL, notificationId);
            }
            return new MarkReadResponse(notificationId, true);
        });
    }

    static String sanitizeFailureReason(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String sanitized = BEARER_PATTERN.matcher(raw.trim()).replaceAll("Bearer [REDACTED]");
        sanitized = RAW_E164_PATTERN.matcher(sanitized).replaceAll("[PHONE_REDACTED]");
        return sanitized;
    }

    private static NotificationChannel parseChannelOptional(String channelParam) {
        if (channelParam == null || channelParam.isBlank()) {
            return null;
        }
        try {
            return NotificationChannel.valueOf(channelParam.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_NOTIFICATION_CHANNEL",
                    "channel must be IN_APP or WHATSAPP"
            );
        }
    }
}
