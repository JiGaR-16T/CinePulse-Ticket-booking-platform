package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scheduled lease-recovery job moving expired {@code SENDING} notification leases
 * ({@code locked_until < NOW()}) safely to {@code DELIVERY_UNKNOWN} with {@code is_auto_retry_safe=FALSE},
 * clearing lease fields without exposing raw {@code lease_token}s and preserving prior attempt rows.
 */
@Component
@Profile("!foundation-smoke")
public class LeaseRecoveryJob {

    private static final Logger log = LoggerFactory.getLogger(LeaseRecoveryJob.class);
    private static final int RECOVERY_BATCH_SIZE = 100;
    private static final int MAX_ITERATIONS = 20;

    private static final String RECOVER_BATCH_SQL = """
            WITH expired AS (
                SELECT n.id, n.locked_by AS previous_locked_by, n.last_reserved_attempt_seq
                FROM public.notifications n
                WHERE n.status = 'SENDING'
                  AND n.locked_until < NOW()
                ORDER BY n.locked_until ASC, n.id ASC
                LIMIT ?
                FOR UPDATE OF n SKIP LOCKED
            )
            UPDATE public.notifications n
            SET status = 'DELIVERY_UNKNOWN',
                is_auto_retry_safe = FALSE,
                locked_by = NULL,
                locked_until = NULL,
                lease_token = NULL,
                next_retry_at = NULL,
                failure_reason = COALESCE(n.failure_reason, 'Worker lease expired before completion; delivery outcome unknown'),
                updated_at = NOW()
            FROM expired e
            WHERE n.id = e.id
              AND n.status = 'SENDING'
            RETURNING n.id, e.previous_locked_by, n.last_reserved_attempt_seq
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AuditService auditService;
    private final AppProperties appProperties;
    private final TransactionTemplate txTemplate;

    public LeaseRecoveryJob(
            JdbcTemplate jdbcTemplate,
            AuditService auditService,
            AppProperties appProperties,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
        this.appProperties = appProperties;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    private record RecoveredLeaseRow(
            long notificationId,
            String previousLockedBy,
            int lastReservedAttemptSeq
    ) {
    }

    @Scheduled(fixedDelayString = "${cinepulse.whatsapp.lease-recovery-fixed-delay-ms:30000}")
    public void sweepExpiredLeases() {
        if (!appProperties.whatsapp().leaseRecoveryEnabled()) {
            return;
        }
        try {
            recoverExpiredLeases();
        } catch (RuntimeException ex) {
            log.error("WhatsApp lease recovery sweep failed: {}",
                    NotificationService.sanitizeFailureReason(ex.getMessage()));
        }
    }

    public int recoverExpiredLeases() {
        int totalRecovered = 0;
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            Integer recoveredInBatch = txTemplate.execute(status -> {
                List<RecoveredLeaseRow> rows = jdbcTemplate.query(
                        RECOVER_BATCH_SQL,
                        (rs, rowNum) -> new RecoveredLeaseRow(
                                rs.getLong("id"),
                                rs.getString("previous_locked_by"),
                                rs.getInt("last_reserved_attempt_seq")
                        ),
                        RECOVERY_BATCH_SIZE
                );
                if (rows.isEmpty()) {
                    return 0;
                }
                for (RecoveredLeaseRow row : rows) {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("recoveryOutcome", NotificationStatus.DELIVERY_UNKNOWN.name());
                    details.put("lastReservedAttemptSeq", row.lastReservedAttemptSeq());
                    if (row.previousLockedBy() != null) {
                        details.put("previousLockedBy", row.previousLockedBy());
                    }
                    auditService.record(
                            null,
                            "NOTIFICATION_SENDING_LEASE_EXPIRED",
                            "NOTIFICATION",
                            row.notificationId(),
                            details
                    );
                }
                return rows.size();
            });
            int count = recoveredInBatch == null ? 0 : recoveredInBatch;
            totalRecovered += count;
            if (count < RECOVERY_BATCH_SIZE) {
                break;
            }
        }
        return totalRecovered;
    }
}
