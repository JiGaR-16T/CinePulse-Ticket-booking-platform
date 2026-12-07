package com.cinepulse.ticket;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.config.AppProperties;
import com.cinepulse.ticket.QrTokenService.GeneratedTicketToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Development-only startup bootstrapper ({@code dev} / {@code local} profiles strictly) that
 * idempotently issues signed {@code ACTIVE} {@code M_TICKET} rows for seeded {@code CONFIRMED}
 * bookings which already have a settled {@code SUCCESS} payment but no {@code tickets} row yet.
 * Never invents HMAC keys or writes static ticket hashes.
 */
@Component
@Profile({"dev", "local"})
public class DemoTicketBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoTicketBootstrapRunner.class);

    private static final String FIND_CONFIRMED_WITHOUT_TICKET_SQL = """
            SELECT b.id
            FROM public.bookings b
            WHERE b.status = 'CONFIRMED'
              AND EXISTS (
                  SELECT 1
                  FROM public.payments p
                  WHERE p.booking_id = b.id
                    AND p.payment_status = 'SUCCESS'
              )
              AND NOT EXISTS (
                  SELECT 1
                  FROM public.tickets t
                  WHERE t.booking_id = b.id
              )
            ORDER BY b.id ASC
            """;

    private final JdbcTemplate jdbcTemplate;
    private final BookingRepository bookingRepository;
    private final TicketRepository ticketRepository;
    private final QrTokenService qrTokenService;
    private final AppProperties appProperties;
    private final Clock clock;
    private final TransactionTemplate writeTx;

    public DemoTicketBootstrapRunner(
            JdbcTemplate jdbcTemplate,
            BookingRepository bookingRepository,
            TicketRepository ticketRepository,
            QrTokenService qrTokenService,
            AppProperties appProperties,
            Clock clock,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.bookingRepository = bookingRepository;
        this.ticketRepository = ticketRepository;
        this.qrTokenService = qrTokenService;
        this.appProperties = appProperties;
        this.clock = clock;
        this.writeTx = new TransactionTemplate(transactionManager);
        this.writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrapMissingDemoTickets();
    }

    /**
     * Scans for confirmed paid bookings missing a ticket row and creates signed {@code ACTIVE}
     * {@code M_TICKET} records using the active server HMAC key version.
     *
     * @return count of tickets created in this invocation (zero on subsequent runs or missing keys)
     */
    public int bootstrapMissingDemoTickets() {
        if (!hasActiveHmacKey()) {
            log.warn(
                    "Skipping DemoTicketBootstrapRunner: APP_TICKET_HMAC_KEYS missing active key version {}",
                    appProperties.security().ticketActiveKeyVersion()
            );
            return 0;
        }

        Integer created = writeTx.execute(status -> {
            List<Long> bookingIds = jdbcTemplate.queryForList(FIND_CONFIRMED_WITHOUT_TICKET_SQL, Long.class);
            if (bookingIds.isEmpty()) {
                return 0;
            }
            Instant now = clock.instant();
            int count = 0;
            for (Long bookingId : bookingIds) {
                Booking lockedBooking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
                if (lockedBooking == null || ticketRepository.findByBookingId(bookingId).isPresent()) {
                    continue;
                }
                GeneratedTicketToken generated = qrTokenService.generate(bookingId);
                Ticket ticket = new Ticket(
                        lockedBooking,
                        generated.ticketCode(),
                        generated.qrNonce(),
                        generated.keyVersion(),
                        generated.qrTokenHash(),
                        TicketDeliveryMode.M_TICKET,
                        TicketStatus.ACTIVE,
                        now
                );
                ticketRepository.saveAndFlush(ticket);
                count++;
                log.info(
                        "Bootstrapped demo ACTIVE ticket code={} for bookingId={} bookingRef={}",
                        generated.ticketCode(),
                        bookingId,
                        lockedBooking.getBookingReference()
                );
            }
            return count;
        });
        return created == null ? 0 : created;
    }

    private boolean hasActiveHmacKey() {
        Map<Integer, String> keys = appProperties.security().ticketHmacKeys();
        if (keys == null || keys.isEmpty()) {
            return false;
        }
        String activeKey = keys.get(appProperties.security().ticketActiveKeyVersion());
        return StringUtils.hasText(activeKey);
    }
}
