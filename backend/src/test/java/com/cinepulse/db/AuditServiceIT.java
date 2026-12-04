package com.cinepulse.db;

import com.cinepulse.common.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class AuditServiceIT extends AbstractSpringFoundationIT {

    @Autowired
    private AuditService auditService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void recordPersistsJsonDetailsAndDedupKeyIsIdempotent() {
        String dedupKey = "audit-dedup-" + UUID.randomUUID();
        boolean first = auditService.record(
                null,
                "FOUNDATION_TEST_EVENT",
                "SYSTEM",
                101L,
                Map.of("source", "AuditServiceIT", "attempt", 1),
                dedupKey
        );
        boolean second = auditService.record(
                null,
                "FOUNDATION_TEST_EVENT",
                "SYSTEM",
                101L,
                Map.of("source", "AuditServiceIT", "attempt", 2),
                dedupKey
        );

        assertThat(first).isTrue();
        assertThat(second).isFalse();

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE event_dedup_key = ?",
                Integer.class,
                dedupKey
        );
        assertThat(count).isEqualTo(1);
    }

    @Test
    void recordInNewTransactionPersistsWhenOuterTransactionRollsBack() {
        String rolledBackAction = "OUTER_ROLLED_BACK_" + UUID.randomUUID();
        String committedAction = "INNER_SECURITY_EVENT_" + UUID.randomUUID();

        transactionTemplate.executeWithoutResult(status -> {
            auditService.record(null, rolledBackAction, "USER", 77L, Map.of("phase", "outer"));
            auditService.recordInNewTransaction(null, committedAction, "USER", 77L, Map.of("phase", "requires_new"));
            status.setRollbackOnly();
        });

        Integer outerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE action = ?",
                Integer.class,
                rolledBackAction
        );
        Integer innerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM public.audit_logs WHERE action = ?",
                Integer.class,
                committedAction
        );

        assertThat(outerCount).isZero();
        assertThat(innerCount).isEqualTo(1);
    }
}
