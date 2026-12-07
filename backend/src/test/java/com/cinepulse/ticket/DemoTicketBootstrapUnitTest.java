package com.cinepulse.ticket;

import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class DemoTicketBootstrapUnitTest {

    @Test
    void logsWarnAndSkipsWhenActiveTicketHmacKeyMissing(CapturedOutput output) {
        AppProperties emptyKeyProps = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp(
                        "MOCK", false, false, "v21.0", "", "", "", "",
                        false, "tpl", 5000, 20000, 120
                ),
                new AppProperties.Security(
                        "jwt-secret-placeholder-1234567890abcdef",
                        "pepper-placeholder-1234567890abcdef",
                        Map.of(),
                        1,
                        List.of("http://localhost:5173"),
                        List.of("https://localhost"),
                        false, 15, 7, 60, 10, 5, 900
                )
        );

        PlatformTransactionManager noopTx = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };

        DemoTicketBootstrapRunner runner = new DemoTicketBootstrapRunner(
                new JdbcTemplate(),
                null,
                null,
                new QrTokenService(emptyKeyProps),
                emptyKeyProps,
                Clock.systemUTC(),
                noopTx
        );

        int created = runner.bootstrapMissingDemoTickets();
        assertThat(created).isZero();
        assertThat(output.getOut() + output.getErr())
                .contains("Skipping DemoTicketBootstrapRunner")
                .contains("APP_TICKET_HMAC_KEYS");
    }
}
