package com.cinepulse.ticket;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.catalog.Format;
import com.cinepulse.catalog.Language;
import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.Screen;
import com.cinepulse.catalog.Theater;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.show.Show;
import com.cinepulse.ticket.TicketDtos.ManualVerifyTicketRequest;
import com.cinepulse.user.User;
import com.cinepulse.user.UserRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TicketServiceUnitTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void hashMismatchOnCustomerTicketRetrievalRecordsAuditInNewTxAndThrowsWithoutPayload() throws Exception {
        TicketRepository ticketRepo = mock(TicketRepository.class);
        BookingRepository bookingRepo = mock(BookingRepository.class);
        BookingSeatRepository seatRepo = mock(BookingSeatRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        QrTokenService qrTokenService = mock(QrTokenService.class);
        AuditService auditService = mock(AuditService.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        TicketService service = new TicketService(
                ticketRepo, bookingRepo, seatRepo, userRepo, qrTokenService, auditService, tx);

        User owner = mock(User.class);
        when(owner.getId()).thenReturn(15L);

        Theater theater = mock(Theater.class);
        when(theater.getId()).thenReturn(2L);
        when(theater.getName()).thenReturn("CinePulse IMAX");
        when(theater.getArea()).thenReturn("Lower Parel");
        when(theater.getTimezone()).thenReturn("Asia/Kolkata");

        Screen screen = mock(Screen.class);
        when(screen.getId()).thenReturn(3L);
        when(screen.getName()).thenReturn("Audi 1");
        when(screen.getTheater()).thenReturn(theater);

        Movie movie = mock(Movie.class);
        when(movie.getId()).thenReturn(4L);
        when(movie.getTitle()).thenReturn("Interstellar");

        Language lang = mock(Language.class);
        when(lang.getName()).thenReturn("English");

        Format fmt = mock(Format.class);
        when(fmt.getCode()).thenReturn("IMAX");

        Show show = mock(Show.class);
        when(show.getId()).thenReturn(5L);
        when(show.getMovie()).thenReturn(movie);
        when(show.getScreen()).thenReturn(screen);
        when(show.getLanguage()).thenReturn(lang);
        when(show.getFormat()).thenReturn(fmt);
        when(show.getStartAt()).thenReturn(Instant.now().plus(1, ChronoUnit.DAYS));
        when(show.getEndAt()).thenReturn(Instant.now().plus(1, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS));

        Booking booking = new Booking(
                "CP-20261206-HSH111", owner, show,
                new BigDecimal("200.00"), new BigDecimal("20.00"), BigDecimal.ZERO, new BigDecimal("220.00"),
                BookingStatus.CONFIRMED, UUID.randomUUID(), Instant.now(), Instant.now().plusSeconds(600)
        );
        setField(booking, "id", 88L);

        Ticket ticket = new Ticket(
                booking, "TKT-0123456789ABCDEF", "secret-nonce-value", 1,
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                TicketDeliveryMode.M_TICKET, TicketStatus.ACTIVE, Instant.now()
        );
        setField(ticket, "id", 99L);

        when(bookingRepo.findDetailedById(88L)).thenReturn(Optional.of(booking));
        when(ticketRepo.findByBookingId(88L)).thenReturn(Optional.of(ticket));
        when(seatRepo.findAllByBookingIdOrderBySeatIdAsc(88L)).thenReturn(List.of());
        when(qrTokenService.regenerate(ticket))
                .thenThrow(new IllegalStateException("Regenerated QR token hash does not match persisted ticket hash"));

        assertThatThrownBy(() -> service.getCustomerTicket(15L, false, 88L))
                .isInstanceOf(IllegalStateException.class);

        verify(auditService).recordInNewTransaction(
                eq(15L),
                eq("TICKET_QR_HASH_MISMATCH"),
                eq("TICKET"),
                eq(99L),
                argThat(details -> !details.toString().contains("secret-nonce-value"))
        );
    }

    @Test
    void manualVerifyValidationRejectsShortOrWhitespaceReasonAndUnknownRefReturnsGenericNotFound() {
        ManualVerifyTicketRequest shortReason = new ManualVerifyTicketRequest(
                "CP-20261206-AAAAAA", "TKT-0123456789ABCDEF", "user@cinepulse.local", 1L, "   too short   ");
        Set<ConstraintViolation<ManualVerifyTicketRequest>> violations = validator.validate(shortReason);
        assertThat(violations).isNotEmpty();

        TicketRepository ticketRepo = mock(TicketRepository.class);
        BookingRepository bookingRepo = mock(BookingRepository.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        TicketService service = new TicketService(
                ticketRepo, bookingRepo, mock(BookingSeatRepository.class), mock(UserRepository.class),
                mock(QrTokenService.class), mock(AuditService.class), tx);

        when(bookingRepo.selectDbNow()).thenReturn(Instant.now());
        when(bookingRepo.findIdByBookingReferenceIgnoreCase(anyString())).thenReturn(Optional.empty());

        ManualVerifyTicketRequest req = new ManualVerifyTicketRequest(
                "CP-20261206-MISSING", "TKT-0123456789ABCDEF", "user@cinepulse.local", 1L,
                "Customer phone battery died at theatre desk");
        assertThatThrownBy(() -> service.manualVerifyTicket(1L, req))
                .isInstanceOf(NotFoundException.class)
                .extracting("code").isEqualTo("TICKET_VERIFICATION_FAILED");
    }

    private static void setField(Object target, String fieldName, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }
}
