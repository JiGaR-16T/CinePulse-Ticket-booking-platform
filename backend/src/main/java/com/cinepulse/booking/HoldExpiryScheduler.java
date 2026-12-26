package com.cinepulse.booking;

import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.StripePaymentEvents.CancelPendingStripeIntentsEvent;
import com.cinepulse.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Scheduled sweeper calling {@code public.fn_release_expired_holds(p_batch_size)} on a fixed delay
 * to transition expired {@code HOLD} bookings to {@code EXPIRED}, release held seats back to
 * {@code AVAILABLE}, and clean up Redis fast-path keys post-commit via ownership-verified Lua compare-DEL.
 */
@Component
@Profile("!foundation-smoke")
@ConditionalOnProperty(
        prefix = "cinepulse.booking",
        name = "hold-sweep-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class HoldExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryScheduler.class);
    private static final int MAX_BATCH_ITERATIONS = 20;
    private static final String CALL_SWEEP_SQL =
            "SELECT booking_id, show_id, seat_id, user_id, idempotency_key FROM public.fn_release_expired_holds(?)";
    private static final String PENDING_STRIPE_INTENTS_SQL =
            "SELECT external_payment_id, checkout_url FROM public.payments WHERE booking_id = ? AND provider_code = 'STRIPE' AND payment_status = 'PENDING'";

    private final JdbcTemplate jdbcTemplate;
    private final RedisSeatLockService redisSeatLockService;
    private final AppProperties appProperties;
    private final TransactionTemplate txTemplate;
    private final ApplicationEventPublisher eventPublisher;

    public HoldExpiryScheduler(
            JdbcTemplate jdbcTemplate,
            RedisSeatLockService redisSeatLockService,
            AppProperties appProperties,
            PlatformTransactionManager transactionManager
    ) {
        this(jdbcTemplate, redisSeatLockService, appProperties, transactionManager, null);
    }

    @Autowired
    public HoldExpiryScheduler(
            JdbcTemplate jdbcTemplate,
            RedisSeatLockService redisSeatLockService,
            AppProperties appProperties,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher eventPublisher
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisSeatLockService = redisSeatLockService;
        this.appProperties = appProperties;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.eventPublisher = eventPublisher;
    }

    private record ReleasedHoldRow(
            long bookingId,
            Long showId,
            Long seatId,
            long userId,
            UUID idempotencyKey
    ) {
    }

    @Scheduled(fixedDelayString = "${cinepulse.booking.hold-sweep-fixed-delay-ms:30000}")
    public void sweep() {
        try {
            runOnce();
        } catch (RuntimeException ex) {
            log.error("Hold expiry sweep iteration failed: {}", ex.getMessage());
        }
    }

    int runOnce() {
        int batchSize = appProperties.booking().holdSweepBatchSize();
        int totalExpiredBookings = 0;

        for (int iteration = 0; iteration < MAX_BATCH_ITERATIONS; iteration++) {
            List<ReleasedHoldRow> batch = txTemplate.execute(status ->
                    jdbcTemplate.query(
                            CALL_SWEEP_SQL,
                            (rs, rowNum) -> new ReleasedHoldRow(
                                    rs.getLong("booking_id"),
                                    rs.getObject("show_id", Long.class),
                                    rs.getObject("seat_id", Long.class),
                                    rs.getLong("user_id"),
                                    rs.getObject("idempotency_key", UUID.class)
                            ),
                            batchSize
                    )
            );
            if (batch == null || batch.isEmpty()) {
                break;
            }

            Set<Long> batchBookingIds = new HashSet<>();
            for (ReleasedHoldRow row : batch) {
                batchBookingIds.add(row.bookingId());
                if (row.showId() != null && row.seatId() != null) {
                    redisSeatLockService.compareAndDeleteQuietly(
                            RedisKeys.holdSeat(row.showId(), row.seatId()),
                            RedisKeys.holdValue(row.userId(), row.idempotencyKey())
                    );
                }
            }
            if (eventPublisher != null) {
                for (Long expiredBookingId : batchBookingIds) {
                    try {
                        List<String> intentAndSessionIds = jdbcTemplate.query(
                                PENDING_STRIPE_INTENTS_SQL,
                                (rs, rowNum) -> {
                                    String pi = rs.getString("external_payment_id");
                                    if (pi != null && !pi.isBlank()) {
                                        return pi;
                                    }
                                    String url = rs.getString("checkout_url");
                                    if (url != null && url.contains("cs_")) {
                                        int idx = url.indexOf("cs_");
                                        int end = idx;
                                        while (end < url.length() && (Character.isLetterOrDigit(url.charAt(end)) || url.charAt(end) == '_')) {
                                            end++;
                                        }
                                        return end > idx + 3 ? url.substring(idx, end) : null;
                                    }
                                    return null;
                                },
                                expiredBookingId
                        ).stream().filter(java.util.Objects::nonNull).toList();
                        if (!intentAndSessionIds.isEmpty()) {
                            eventPublisher.publishEvent(new CancelPendingStripeIntentsEvent(intentAndSessionIds));
                        }
                    } catch (RuntimeException ex) {
                        log.warn("Stripe intent cleanup skipped for expired booking {}: {}",
                                expiredBookingId, ex.getMessage());
                    }
                }
            }
            totalExpiredBookings += batchBookingIds.size();

            if (batchBookingIds.size() < batchSize) {
                break;
            }
        }
        return totalExpiredBookings;
    }
}
