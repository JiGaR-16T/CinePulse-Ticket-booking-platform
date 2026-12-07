package com.cinepulse.ticket;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeat;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.show.Show;
import com.cinepulse.show.ShowStatus;
import com.cinepulse.ticket.QrTokenService.VerifiedQrToken;
import com.cinepulse.ticket.TicketDtos.CustomerTicketResponse;
import com.cinepulse.ticket.TicketDtos.ManualVerifyTicketRequest;
import com.cinepulse.ticket.TicketDtos.ManualVerifyTicketResponse;
import com.cinepulse.ticket.TicketDtos.TicketSeatDto;
import com.cinepulse.ticket.TicketDtos.TicketShowInfoDto;
import com.cinepulse.ticket.TicketDtos.ValidateQrRequest;
import com.cinepulse.ticket.TicketDtos.ValidateTicketResponse;
import com.cinepulse.user.User;
import com.cinepulse.user.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Customer ticket pass retrieval (with cancelled {@code VOIDED} pass handling and Approach A
 * QR regeneration), gate QR scan validation, and admin manual desk verification.
 */
@Service
@Profile("!foundation-smoke")
public class TicketService {

    public static final String DEMO_NOTICE =
            "CinePulse Demo Ticket \u2014 Simulation Pass (Not Valid at Commercial Cinemas)";

    private static final DateTimeFormatter LOCAL_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter LOCAL_TIME_FORMAT =
            DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private final TicketRepository ticketRepository;
    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final UserRepository userRepository;
    private final QrTokenService qrTokenService;
    private final AuditService auditService;
    private final TransactionTemplate readCommittedTx;
    private final TransactionTemplate readOnlyTx;

    public TicketService(
            TicketRepository ticketRepository,
            BookingRepository bookingRepository,
            BookingSeatRepository bookingSeatRepository,
            UserRepository userRepository,
            QrTokenService qrTokenService,
            AuditService auditService,
            PlatformTransactionManager transactionManager
    ) {
        this.ticketRepository = ticketRepository;
        this.bookingRepository = bookingRepository;
        this.bookingSeatRepository = bookingSeatRepository;
        this.userRepository = userRepository;
        this.qrTokenService = qrTokenService;
        this.auditService = auditService;

        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    /**
     * Retrieves ticket pass for a booking owner or admin following spec Section 9.4:
     * checks {@code tickets.status == VOIDED} first (returning {@code 200} with {@code qrPayload = null}),
     * otherwise requires {@code bookings.status == CONFIRMED} and regenerates QR strictly for {@code M_TICKET}.
     */
    public CustomerTicketResponse getCustomerTicket(long callerUserId, boolean isAdmin, long bookingId) {
        if (bookingId <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }

        return readOnlyTx.execute(status -> {
            Booking booking = bookingRepository.findDetailedById(bookingId)
                    .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

            if (!isAdmin && !booking.getUser().getId().equals(callerUserId)) {
                throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
            }

            Ticket ticket = ticketRepository.findByBookingId(bookingId)
                    .orElseThrow(() -> new ConflictException(
                            "TICKET_NOT_ISSUED",
                            "No ticket exists for this booking (" + booking.getStatus() + ")"
                    ));

            List<TicketSeatDto> seatDtos = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(bookingId)
                    .stream()
                    .map(TicketService::toSeatDto)
                    .toList();
            TicketShowInfoDto showInfo = toShowInfoDto(booking.getShow());

            // Spec Section 9.4: check VOIDED before requiring bookings.status == CONFIRMED
            if (ticket.getStatus() == TicketStatus.VOIDED) {
                return new CustomerTicketResponse(
                        ticket.getTicketCode(),
                        booking.getBookingReference(),
                        ticket.getKeyVersion(),
                        TicketStatus.VOIDED,
                        ticket.getDeliveryMode(),
                        null,
                        ticket.getIssuedAt(),
                        null,
                        ticket.getVoidedAt(),
                        showInfo,
                        seatDtos,
                        DEMO_NOTICE
                );
            }

            if (booking.getStatus() != BookingStatus.CONFIRMED) {
                throw new ConflictException(
                        "BOOKING_NOT_CONFIRMED",
                        "Ticket is unavailable for booking status " + booking.getStatus()
                );
            }

            String qrPayload = null;
            if (ticket.getDeliveryMode() == TicketDeliveryMode.M_TICKET) {
                try {
                    qrPayload = qrTokenService.regenerate(ticket);
                } catch (IllegalStateException ex) {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("bookingId", bookingId);
                    details.put("ticketCode", ticket.getTicketCode());
                    details.put("keyVersion", ticket.getKeyVersion());
                    details.put("error", ex.getMessage());
                    auditService.recordInNewTransaction(
                            callerUserId,
                            "TICKET_QR_HASH_MISMATCH",
                            "TICKET",
                            ticket.getId(),
                            details
                    );
                    throw ex;
                }
            }

            return new CustomerTicketResponse(
                    ticket.getTicketCode(),
                    booking.getBookingReference(),
                    ticket.getKeyVersion(),
                    ticket.getStatus(),
                    ticket.getDeliveryMode(),
                    qrPayload,
                    ticket.getIssuedAt(),
                    ticket.getScannedAt(),
                    ticket.getVoidedAt(),
                    showInfo,
                    seatDtos,
                    DEMO_NOTICE
            );
        });
    }

    /**
     * Gate QR validation ({@code ROLE_ADMIN}): accepts signed {@code M_TICKET} passes only,
     * verifies key-versioned HMAC-SHA256 in constant time, locks {@code bookings -> tickets},
     * and atomically transitions {@code ACTIVE -> USED}.
     */
    public ValidateTicketResponse validateQrTicket(long adminUserId, ValidateQrRequest request) {
        String qrPayload = request == null ? null : request.qrPayload();
        VerifiedQrToken verified = qrTokenService.parseAndVerify(qrPayload)
                .orElseThrow(() -> new BadRequestException(
                        "INVALID_QR_PAYLOAD",
                        "Invalid or tampered QR ticket payload"
                ));

        return readCommittedTx.execute(txStatus -> {
            Instant dbNow = bookingRepository.selectDbNow();

            // Global lock order: bookings -> tickets (without locking movie/theater rows)
            Booking booking = bookingRepository.findByIdForUpdate(verified.bookingId())
                    .orElseThrow(() -> new BadRequestException(
                            "INVALID_QR_PAYLOAD",
                            "QR ticket does not match a known booking"
                    ));

            Ticket ticket = ticketRepository.findByBookingIdForUpdate(booking.getId())
                    .orElseThrow(() -> new ConflictException(
                            "TICKET_NOT_ISSUED",
                            "No ticket exists for booking " + booking.getId()
                    ));

            String providedHash = QrTokenService.sha256HexLower(qrPayload);
            if (ticket.getQrTokenHash() == null
                    || !MessageDigest.isEqual(
                            providedHash.getBytes(StandardCharsets.UTF_8),
                            ticket.getQrTokenHash().getBytes(StandardCharsets.UTF_8))) {
                throw new BadRequestException("INVALID_QR_PAYLOAD", "QR digest mismatch");
            }

            if (ticket.getDeliveryMode() != TicketDeliveryMode.M_TICKET) {
                throw new BadRequestException(
                        "PICKUP_TICKET_NOT_SCANNABLE",
                        "BOX_OFFICE_PICKUP passes cannot be scanned via QR validate; use manual-verify"
                );
            }

            if (ticket.getStatus() == TicketStatus.VOIDED) {
                throw new ConflictException("TICKET_VOIDED", "Ticket voided");
            }
            if (ticket.getStatus() == TicketStatus.USED) {
                throw new ConflictException("TICKET_ALREADY_USED", "Duplicate scan");
            }
            if (booking.getStatus() != BookingStatus.CONFIRMED) {
                throw new ConflictException("BOOKING_NOT_CONFIRMED", "Booking is not confirmed");
            }

            Show show = booking.getShow();
            if (show.getStatus() != ShowStatus.SCHEDULED) {
                throw new ConflictException("SHOW_NOT_SCHEDULED", "Show is not scheduled");
            }

            User adminUserRef = userRepository.getReferenceById(adminUserId);
            ticket.markUsed(adminUserRef, dbNow);
            ticketRepository.saveAndFlush(ticket);

            List<String> seatNumbers = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(booking.getId())
                    .stream()
                    .map(BookingSeat::getSeatNumberSnapshot)
                    .toList();
            String movieTitle = show.getMovie().getTitle();

            Map<String, Object> auditDetails = new LinkedHashMap<>();
            auditDetails.put("ticketId", ticket.getId());
            auditDetails.put("bookingId", booking.getId());
            auditDetails.put("bookingReference", booking.getBookingReference());
            auditDetails.put("ticketCode", ticket.getTicketCode());
            auditDetails.put("showId", show.getId());
            auditService.record(adminUserId, "TICKET_QR_VALIDATE", "TICKET", ticket.getId(), auditDetails);

            return new ValidateTicketResponse(
                    true,
                    ticket.getTicketCode(),
                    TicketStatus.USED,
                    seatNumbers,
                    movieTitle,
                    dbNow
            );
        });
    }

    /**
     * Multi-factor box-office pickup / supervisor desk verification ({@code ROLE_ADMIN}):
     * requires matching {@code bookingReference + ticketCode + attendeeEmailOrPhone + showId}
     * without revealing which factor mismatched ({@code 404}).
     */
    public ManualVerifyTicketResponse manualVerifyTicket(long adminUserId, ManualVerifyTicketRequest request) {
        return readCommittedTx.execute(txStatus -> {
            Instant dbNow = bookingRepository.selectDbNow();

            Long bookingId = bookingRepository.findIdByBookingReferenceIgnoreCase(request.bookingReference())
                    .orElseThrow(TicketService::verificationNotFound);

            // Global lock order: bookings -> tickets
            Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                    .orElseThrow(TicketService::verificationNotFound);
            Ticket ticket = ticketRepository.findByBookingIdForUpdate(booking.getId())
                    .orElseThrow(TicketService::verificationNotFound);

            if (!matchesAllFactors(booking, ticket, request)) {
                throw verificationNotFound();
            }

            if (ticket.getStatus() == TicketStatus.VOIDED) {
                throw new ConflictException("TICKET_VOIDED", "Ticket voided");
            }
            if (ticket.getStatus() == TicketStatus.USED) {
                throw new ConflictException("TICKET_ALREADY_USED", "Duplicate verification: ticket already used");
            }
            if (booking.getStatus() != BookingStatus.CONFIRMED) {
                throw new ConflictException("BOOKING_NOT_CONFIRMED", "Booking is not confirmed");
            }
            Show show = booking.getShow();
            if (show.getStatus() != ShowStatus.SCHEDULED) {
                throw new ConflictException("SHOW_NOT_SCHEDULED", "Show is not scheduled");
            }

            User adminUserRef = userRepository.getReferenceById(adminUserId);
            ticket.markUsed(adminUserRef, dbNow);
            ticketRepository.saveAndFlush(ticket);

            Map<String, Object> auditDetails = new LinkedHashMap<>();
            auditDetails.put("ticketId", ticket.getId());
            auditDetails.put("bookingId", booking.getId());
            auditDetails.put("bookingReference", booking.getBookingReference());
            auditDetails.put("ticketCode", ticket.getTicketCode());
            auditDetails.put("showId", show.getId());
            auditDetails.put("deliveryMode", ticket.getDeliveryMode().name());
            auditDetails.put("verifiedByAdminId", adminUserId);
            auditDetails.put("reason", request.reason());
            auditService.record(adminUserId, "TICKET_MANUAL_VERIFY", "TICKET", ticket.getId(), auditDetails);

            return new ManualVerifyTicketResponse(
                    true,
                    ticket.getTicketCode(),
                    ticket.getDeliveryMode(),
                    TicketStatus.USED,
                    adminUserId,
                    dbNow
            );
        });
    }

    private static boolean matchesAllFactors(
            Booking booking,
            Ticket ticket,
            ManualVerifyTicketRequest request
    ) {
        if (!booking.getBookingReference().equalsIgnoreCase(request.bookingReference())) {
            return false;
        }
        if (!ticket.getTicketCode().equalsIgnoreCase(request.ticketCode())) {
            return false;
        }
        if (!booking.getShow().getId().equals(request.showId())) {
            return false;
        }
        User owner = booking.getUser();
        String attendee = request.attendeeEmailOrPhone();
        boolean emailMatch = owner.getEmail() != null && owner.getEmail().equalsIgnoreCase(attendee);
        boolean phoneMatch = StringUtils.hasText(owner.getPhone()) && owner.getPhone().trim().equals(attendee);
        return emailMatch || phoneMatch;
    }

    private static NotFoundException verificationNotFound() {
        return new NotFoundException(
                "TICKET_VERIFICATION_FAILED",
                "No matching ticket found for the provided verification details"
        );
    }

    private static TicketShowInfoDto toShowInfoDto(Show show) {
        ZoneId zoneId = ZoneId.of(show.getScreen().getTheater().getTimezone());
        ZonedDateTime localStart = show.getStartAt().atZone(zoneId);
        return new TicketShowInfoDto(
                show.getId(),
                show.getMovie().getId(),
                show.getMovie().getTitle(),
                show.getMovie().getPosterUrl(),
                show.getMovie().getCertification(),
                show.getFormat().getCode(),
                show.getLanguage().getName(),
                show.getScreen().getTheater().getId(),
                show.getScreen().getTheater().getName(),
                show.getScreen().getTheater().getArea(),
                show.getScreen().getTheater().getTimezone(),
                show.getScreen().getId(),
                show.getScreen().getName(),
                show.getStartAt(),
                show.getEndAt(),
                LOCAL_DATE_FORMAT.format(localStart),
                LOCAL_TIME_FORMAT.format(localStart)
        );
    }

    private static TicketSeatDto toSeatDto(BookingSeat bs) {
        return new TicketSeatDto(
                bs.getId().getSeatId(),
                bs.getSeatNumberSnapshot(),
                bs.getSeatCategorySnapshot(),
                bs.getSeatPrice()
        );
    }
}
