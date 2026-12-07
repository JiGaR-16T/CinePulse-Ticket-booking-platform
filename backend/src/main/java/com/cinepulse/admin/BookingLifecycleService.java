package com.cinepulse.admin;

import com.cinepulse.admin.AdminBookingDtos.AdminBookingDto;
import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingDtos.BookingDetailDto;
import com.cinepulse.booking.BookingDtos.BookingPaymentSummaryDto;
import com.cinepulse.booking.BookingDtos.BookingPricingDto;
import com.cinepulse.booking.BookingDtos.BookingRefundSummaryDto;
import com.cinepulse.booking.BookingDtos.BookingShowSummaryDto;
import com.cinepulse.booking.BookingDtos.BookingStatusHistoryDto;
import com.cinepulse.booking.BookingDtos.BookingSummaryDto;
import com.cinepulse.booking.BookingDtos.BookingTab;
import com.cinepulse.booking.BookingDtos.BookingTicketSummaryDto;
import com.cinepulse.booking.BookingDtos.CancelBookingResponse;
import com.cinepulse.booking.BookingDtos.HoldSeatDto;
import com.cinepulse.booking.BookingPostPaymentPort;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.booking.BookingSeat;
import com.cinepulse.booking.BookingSeatRepository;
import com.cinepulse.booking.BookingStatus;
import com.cinepulse.booking.BookingStatusHistory;
import com.cinepulse.booking.BookingStatusHistoryRepository;
import com.cinepulse.booking.RedisSeatLockService;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.config.AppProperties;
import com.cinepulse.notification.BookingNotificationOutbox;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.refund.Refund;
import com.cinepulse.refund.RefundDtos.CancellationRefundResult;
import com.cinepulse.refund.RefundRepository;
import com.cinepulse.refund.RefundService;
import com.cinepulse.show.Show;
import com.cinepulse.show.ShowSeat;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.ticket.Ticket;
import com.cinepulse.ticket.TicketRepository;
import com.cinepulse.ticket.TicketStatus;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Post-payment booking query views, self-service cancellation, and administrative booking override
 * orchestration adhering strictly to Section 9.2 global lock ordering
 * ({@code bookings -> show_seats -> tickets -> payments -> refunds}).
 */
@Service
@Profile("!foundation-smoke")
public class BookingLifecycleService implements BookingPostPaymentPort {

    private static final int MAX_PAGE_SIZE = 50;
    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final DateTimeFormatter LOCAL_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter LOCAL_TIME_FORMAT =
            DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private static final String MY_BOOKINGS_SELECT_SQL = """
            SELECT b.id AS booking_id, b.booking_reference, b.status, b.created_at, b.total_price,
                   sh.id AS show_id, sh.start_at AS show_start_at, sh.end_at AS show_end_at,
                   t.timezone AS theater_timezone, t.name AS theater_name,
                   m.id AS movie_id, m.title AS movie_title, m.poster_url,
                   f.code AS format_code, l.name AS language_name, sc.name AS screen_name,
                   (tkt.id IS NOT NULL) AS has_issued_ticket,
                   tkt.status AS ticket_status,
                   p.payment_status AS latest_payment_status,
                   p.amount AS latest_payment_amount,
                   r.refund_status AS latest_refund_status
            FROM public.bookings b
            INNER JOIN public.shows sh ON sh.id = b.show_id
            INNER JOIN public.movies m ON m.id = sh.movie_id
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            INNER JOIN public.formats f ON f.id = sh.format_id
            INNER JOIN public.languages l ON l.id = sh.language_id
            LEFT JOIN public.tickets tkt ON tkt.booking_id = b.id
            LEFT JOIN LATERAL (
                SELECT pay.payment_status, pay.amount
                FROM public.payments pay
                WHERE pay.booking_id = b.id
                ORDER BY pay.created_at DESC, pay.id DESC
                LIMIT 1
            ) p ON TRUE
            LEFT JOIN LATERAL (
                SELECT ref.refund_status
                FROM public.refunds ref
                WHERE ref.booking_id = b.id
                ORDER BY ref.created_at DESC, ref.id DESC
                LIMIT 1
            ) r ON TRUE
            WHERE b.user_id = ?
            """;

    private static final String MY_BOOKINGS_COUNT_SQL = """
            SELECT COUNT(*)
            FROM public.bookings b
            INNER JOIN public.shows sh ON sh.id = b.show_id
            WHERE b.user_id = ?
            """;

    private static final String ADMIN_BOOKINGS_SELECT_SQL = """
            SELECT b.id AS booking_id, b.booking_reference, b.status,
                   b.ticket_subtotal, b.convenience_fee, b.discount_amount, b.total_price,
                   b.created_at, b.confirmed_at, b.cancelled_at,
                   u.id AS customer_id, u.name AS customer_name, u.email AS customer_email,
                   sh.id AS show_id, sh.start_at AS show_start_at,
                   m.title AS movie_title, t.name AS theater_name, sc.name AS screen_name,
                   p.payment_status AS latest_payment_status,
                   p.payment_mode AS latest_payment_mode,
                   p.amount AS latest_payment_amount,
                   r.refund_status AS latest_refund_status
            FROM public.bookings b
            INNER JOIN public.users u ON u.id = b.user_id
            INNER JOIN public.shows sh ON sh.id = b.show_id
            INNER JOIN public.movies m ON m.id = sh.movie_id
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            LEFT JOIN LATERAL (
                SELECT pay.payment_status, pay.payment_mode, pay.amount
                FROM public.payments pay
                WHERE pay.booking_id = b.id
                ORDER BY pay.created_at DESC, pay.id DESC
                LIMIT 1
            ) p ON TRUE
            LEFT JOIN LATERAL (
                SELECT ref.refund_status
                FROM public.refunds ref
                WHERE ref.booking_id = b.id
                ORDER BY ref.created_at DESC, ref.id DESC
                LIMIT 1
            ) r ON TRUE
            WHERE 1 = 1
            """;

    private static final String ADMIN_BOOKINGS_COUNT_SQL = """
            SELECT COUNT(*)
            FROM public.bookings b
            WHERE 1 = 1
            """;

    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final ShowSeatRepository showSeatRepository;
    private final TicketRepository ticketRepository;
    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final RefundService refundService;
    private final BookingNotificationOutbox bookingNotificationOutbox;
    private final RedisSeatLockService redisSeatLockService;
    private final AuditService auditService;
    private final AppProperties appProperties;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate readCommittedTx;
    private final TransactionTemplate readOnlyTx;

    public BookingLifecycleService(
            BookingRepository bookingRepository,
            BookingSeatRepository bookingSeatRepository,
            BookingStatusHistoryRepository bookingStatusHistoryRepository,
            ShowSeatRepository showSeatRepository,
            TicketRepository ticketRepository,
            PaymentRepository paymentRepository,
            RefundRepository refundRepository,
            RefundService refundService,
            BookingNotificationOutbox bookingNotificationOutbox,
            RedisSeatLockService redisSeatLockService,
            AuditService auditService,
            AppProperties appProperties,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager
    ) {
        this.bookingRepository = bookingRepository;
        this.bookingSeatRepository = bookingSeatRepository;
        this.bookingStatusHistoryRepository = bookingStatusHistoryRepository;
        this.showSeatRepository = showSeatRepository;
        this.ticketRepository = ticketRepository;
        this.paymentRepository = paymentRepository;
        this.refundRepository = refundRepository;
        this.refundService = refundService;
        this.bookingNotificationOutbox = bookingNotificationOutbox;
        this.redisSeatLockService = redisSeatLockService;
        this.auditService = auditService;
        this.appProperties = appProperties;
        this.jdbcTemplate = jdbcTemplate;

        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    private record CancelTxResult(
            CancelBookingResponse response,
            Long holdShowId,
            Long holdUserId,
            UUID holdIdempotencyKey,
            List<Long> holdReleasedSeatIds
    ) {
    }

    private record CancelEligibility(boolean canCancel, String disabledReason, String problemCode) {
    }

    @Override
    public BookingDetailDto getBookingDetails(long callerUserId, boolean isAdmin, long bookingId) {
        if (bookingId <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }

        return readOnlyTx.execute(txStatus -> {
            Booking booking = bookingRepository.findDetailedById(bookingId)
                    .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));
            if (!isAdmin && !booking.getUser().getId().equals(callerUserId)) {
                throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
            }

            Instant dbNow = bookingRepository.selectDbNow();
            List<HoldSeatDto> seats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(bookingId)
                    .stream()
                    .map(bs -> new HoldSeatDto(
                            bs.getId().getSeatId(),
                            bs.getSeatNumberSnapshot(),
                            bs.getSeatCategorySnapshot(),
                            bs.getSeatPrice()
                    ))
                    .toList();

            Optional<Payment> latestPaymentOpt =
                    paymentRepository.findTopByBookingIdOrderByCreatedAtDescIdDesc(bookingId);
            BookingPaymentSummaryDto paymentDto = latestPaymentOpt.map(p -> new BookingPaymentSummaryDto(
                    p.getId(),
                    p.getPaymentMode(),
                    p.getProviderCode().name(),
                    p.getPaymentMethod().name(),
                    p.getPaymentStatus().name(),
                    p.getAmount(),
                    p.getCreatedAt(),
                    p.getPaidAt(),
                    p.getTransactionRef()
            )).orElse(null);

            List<BookingRefundSummaryDto> refundDtos = refundRepository
                    .findAllByBookingIdOrderByCreatedAtAscIdAsc(bookingId)
                    .stream()
                    .map(r -> new BookingRefundSummaryDto(
                            r.getId(),
                            r.getRefundRef(),
                            r.getRefundMode(),
                            r.getRefundStatus().name(),
                            r.getAmount(),
                            r.getReason(),
                            r.getCreatedAt(),
                            r.getCompletedAt()
                    ))
                    .toList();

            List<BookingStatusHistoryDto> historyDtos = bookingStatusHistoryRepository
                    .findAllByBookingIdOrderByChangedAtAscIdAsc(bookingId)
                    .stream()
                    .map(h -> new BookingStatusHistoryDto(
                            h.getOldStatus(),
                            h.getNewStatus(),
                            h.getReason(),
                            h.getChangedAt()
                    ))
                    .toList();

            Ticket ticket = ticketRepository.findByBookingId(bookingId).orElse(null);
            BookingTicketSummaryDto ticketSummary = ticket == null ? null : new BookingTicketSummaryDto(
                    ticket.getTicketCode(),
                    ticket.getStatus().name(),
                    ticket.getDeliveryMode().name()
            );

            Show show = booking.getShow();
            CancelEligibility eligibility = evaluateCustomerCancelEligibility(
                    booking,
                    show,
                    ticket,
                    dbNow,
                    appProperties.booking().cancelCutoffHours()
            );

            ZoneId zone = ZoneId.of(show.getScreen().getTheater().getTimezone());
            ZonedDateTime localStart = show.getStartAt().atZone(zone);
            BookingShowSummaryDto showDto = new BookingShowSummaryDto(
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
                    show.getScreen().getTheater().getCity().getName(),
                    show.getScreen().getTheater().getTimezone(),
                    show.getScreen().getTheater().isAllowsCancellation(),
                    show.getScreen().getId(),
                    show.getScreen().getName(),
                    show.getStartAt(),
                    show.getEndAt(),
                    OffsetDateTime.ofInstant(show.getStartAt(), zone).toString(),
                    LOCAL_DATE_FORMAT.format(localStart),
                    LOCAL_TIME_FORMAT.format(localStart),
                    show.getStatus().name()
            );

            BookingPricingDto pricingDto = new BookingPricingDto(
                    booking.getTicketSubtotal(),
                    booking.getConvenienceFee(),
                    booking.getDiscountAmount(),
                    booking.getTotalPrice(),
                    booking.getCoupon() == null ? null : booking.getCoupon().getCode()
            );

            return new BookingDetailDto(
                    booking.getId(),
                    booking.getBookingReference(),
                    booking.getStatus(),
                    booking.getCreatedAt(),
                    booking.getHoldExpiresAt(),
                    dbNow,
                    booking.getConfirmedAt(),
                    booking.getCancelledAt(),
                    showDto,
                    seats,
                    pricingDto,
                    paymentDto,
                    refundDtos,
                    historyDtos,
                    eligibility.canCancel(),
                    eligibility.disabledReason(),
                    ticketSummary
            );
        });
    }

    @Override
    public PageResponse<BookingSummaryDto> listMyBookings(long userId, String tabParam, int page, int size) {
        validatePagination(page, size);
        BookingTab tab = parseTab(tabParam);

        return readOnlyTx.execute(txStatus -> {
            String tabClause = switch (tab) {
                case UPCOMING -> " AND b.status = 'CONFIRMED' AND sh.end_at >= NOW()";
                case PAST -> " AND b.status = 'CONFIRMED' AND sh.end_at < NOW()";
                case CANCELLED_AND_FAILED -> " AND b.status IN ('CANCELLED', 'FAILED', 'EXPIRED')";
            };

            Long total = jdbcTemplate.queryForObject(
                    MY_BOOKINGS_COUNT_SQL + tabClause,
                    Long.class,
                    userId
            );
            long totalElements = total == null ? 0L : total;
            if (totalElements == 0) {
                return new PageResponse<>(List.of(), page, size, 0L, 0, true);
            }

            List<Map<String, Object>> rawRows = jdbcTemplate.queryForList(
                    MY_BOOKINGS_SELECT_SQL + tabClause + " ORDER BY b.created_at DESC, b.id DESC LIMIT ? OFFSET ?",
                    userId, size, (long) page * size
            );
            Map<Long, List<String>> seatNumbersByBooking = loadSeatNumbersByBookingIds(rawRows);

            List<BookingSummaryDto> content = new ArrayList<>(rawRows.size());
            for (Map<String, Object> row : rawRows) {
                long bkId = ((Number) row.get("booking_id")).longValue();
                BookingStatus bkStatus = BookingStatus.valueOf((String) row.get("status"));
                Instant showStart = ((Timestamp) row.get("show_start_at")).toInstant();
                Instant showEnd = ((Timestamp) row.get("show_end_at")).toInstant();
                String timezone = (String) row.get("theater_timezone");
                ZonedDateTime localStart = showStart.atZone(ZoneId.of(timezone));
                List<String> seatNums = seatNumbersByBooking.getOrDefault(bkId, List.of());

                String refundStatus = resolveEffectiveRefundStatus(
                        bkStatus,
                        (String) row.get("latest_payment_status"),
                        (BigDecimal) row.get("latest_payment_amount"),
                        (String) row.get("latest_refund_status")
                );

                content.add(new BookingSummaryDto(
                        bkId,
                        (String) row.get("booking_reference"),
                        bkStatus,
                        ((Timestamp) row.get("created_at")).toInstant(),
                        ((Number) row.get("show_id")).longValue(),
                        showStart,
                        showEnd,
                        timezone,
                        LOCAL_DATE_FORMAT.format(localStart),
                        LOCAL_TIME_FORMAT.format(localStart),
                        ((Number) row.get("movie_id")).longValue(),
                        (String) row.get("movie_title"),
                        (String) row.get("poster_url"),
                        (String) row.get("format_code"),
                        (String) row.get("language_name"),
                        (String) row.get("theater_name"),
                        (String) row.get("screen_name"),
                        seatNums.size(),
                        seatNums,
                        (BigDecimal) row.get("total_price"),
                        Boolean.TRUE.equals(row.get("has_issued_ticket")),
                        (String) row.get("ticket_status"),
                        refundStatus
                ));
            }

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(content, page, size, totalElements, totalPages, isLast);
        });
    }

    public PageResponse<AdminBookingDto> listAdminBookings(
            String statusParam,
            Long showId,
            String refParam,
            int page,
            int size
    ) {
        return listAdminBookings(statusParam, showId, refParam, null, null, page, size);
    }

    public PageResponse<AdminBookingDto> listAdminBookings(
            String statusParam,
            Long showId,
            String refParam,
            LocalDate from,
            LocalDate to,
            int page,
            int size
    ) {
        validatePagination(page, size);
        BookingStatus statusFilter = parseBookingStatus(statusParam);
        if (showId != null && showId <= 0) {
            throw new BadRequestException("INVALID_SHOW_ID", "showId must be positive");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BadRequestException("INVALID_DATE_RANGE", "from date must not be after to date");
        }
        String refPattern = toLowerLikePattern(refParam);
        ZoneId istZone = ZoneId.of("Asia/Kolkata");
        Instant fromInstant = from == null ? null : from.atStartOfDay(istZone).toInstant();
        Instant toExclusiveInstant = to == null ? null : to.plusDays(1).atStartOfDay(istZone).toInstant();

        return readOnlyTx.execute(txStatus -> {
            StringBuilder where = new StringBuilder();
            List<Object> params = new ArrayList<>();
            if (statusFilter != null) {
                where.append(" AND b.status = ?");
                params.add(statusFilter.name());
            }
            if (showId != null) {
                where.append(" AND b.show_id = ?");
                params.add(showId);
            }
            if (refPattern != null) {
                where.append(" AND LOWER(b.booking_reference) LIKE ? ESCAPE '\\'");
                params.add(refPattern);
            }
            if (fromInstant != null) {
                where.append(" AND b.created_at >= ?");
                params.add(Timestamp.from(fromInstant));
            }
            if (toExclusiveInstant != null) {
                where.append(" AND b.created_at < ?");
                params.add(Timestamp.from(toExclusiveInstant));
            }

            Long total = jdbcTemplate.queryForObject(
                    ADMIN_BOOKINGS_COUNT_SQL + where,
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

            List<Map<String, Object>> rawRows = jdbcTemplate.queryForList(
                    ADMIN_BOOKINGS_SELECT_SQL + where + " ORDER BY b.created_at DESC, b.id DESC LIMIT ? OFFSET ?",
                    pageParams.toArray()
            );
            Map<Long, List<String>> seatNumbersByBooking = loadSeatNumbersByBookingIds(rawRows);

            List<AdminBookingDto> content = new ArrayList<>(rawRows.size());
            for (Map<String, Object> row : rawRows) {
                long bkId = ((Number) row.get("booking_id")).longValue();
                BookingStatus bkStatus = BookingStatus.valueOf((String) row.get("status"));
                List<String> seatNums = seatNumbersByBooking.getOrDefault(bkId, List.of());
                String payModeRaw = (String) row.get("latest_payment_mode");
                Timestamp confTs = (Timestamp) row.get("confirmed_at");
                Timestamp cancTs = (Timestamp) row.get("cancelled_at");

                String refundStatus = resolveEffectiveRefundStatus(
                        bkStatus,
                        (String) row.get("latest_payment_status"),
                        (BigDecimal) row.get("latest_payment_amount"),
                        (String) row.get("latest_refund_status")
                );

                content.add(new AdminBookingDto(
                        bkId,
                        (String) row.get("booking_reference"),
                        bkStatus,
                        ((Number) row.get("customer_id")).longValue(),
                        (String) row.get("customer_name"),
                        (String) row.get("customer_email"),
                        ((Number) row.get("show_id")).longValue(),
                        (String) row.get("movie_title"),
                        (String) row.get("theater_name"),
                        (String) row.get("screen_name"),
                        ((Timestamp) row.get("show_start_at")).toInstant(),
                        seatNums.size(),
                        seatNums,
                        (BigDecimal) row.get("ticket_subtotal"),
                        (BigDecimal) row.get("convenience_fee"),
                        (BigDecimal) row.get("discount_amount"),
                        (BigDecimal) row.get("total_price"),
                        (String) row.get("latest_payment_status"),
                        payModeRaw == null ? null : PaymentMode.valueOf(payModeRaw),
                        refundStatus,
                        ((Timestamp) row.get("created_at")).toInstant(),
                        confTs == null ? null : confTs.toInstant(),
                        cancTs == null ? null : cancTs.toInstant()
                ));
            }

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(content, page, size, totalElements, totalPages, isLast);
        });
    }

    @Override
    public CancelBookingResponse cancelCustomerBooking(long userId, long bookingId, String reason) {
        if (bookingId <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }
        String cleanReason = sanitizeReason(reason, "Customer cancelled booking");

        CancelTxResult result = readCommittedTx.execute(txStatus ->
                executeCustomerCancelInTx(userId, bookingId, cleanReason)
        );
        if (result == null) {
            throw new IllegalStateException("Cancellation transaction returned null");
        }
        return result.response();
    }

    public CancelBookingResponse cancelBookingAdminOverride(long actorAdminId, long bookingId, String reason) {
        if (bookingId <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }
        String cleanReason = sanitizeReason(reason, "Cancelled by administrator override");

        CancelTxResult result = readCommittedTx.execute(txStatus ->
                executeAdminOverrideCancelInTx(actorAdminId, bookingId, cleanReason)
        );
        if (result == null) {
            throw new IllegalStateException("Admin cancellation transaction returned null");
        }
        cleanRedisForHoldIfNeeded(result);
        return result.response();
    }

    private CancelTxResult executeCustomerCancelInTx(long userId, long bookingId, String cleanReason) {
        Instant dbNow = bookingRepository.selectDbNow();

        // Global lock order: 1. bookings
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

        if (!booking.getUser().getId().equals(userId)) {
            throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
        }

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new ConflictException("BOOKING_ALREADY_CANCELLED", "Booking is already cancelled");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new ConflictException(
                    "BOOKING_NOT_CONFIRMED",
                    "Only CONFIRMED bookings can be cancelled via this endpoint"
            );
        }

        long showId = booking.getShow().getId();
        List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(bookingId);
        List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();

        // Global lock order: 2. show_seats ascending
        List<ShowSeat> lockedSeats = seatIds.isEmpty()
                ? List.of()
                : showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);

        // Global lock order: 3. tickets
        Ticket ticket = ticketRepository.findByBookingIdForUpdate(bookingId).orElse(null);

        // Global lock order: 4. payments
        Payment successPayment = paymentRepository.findSuccessByBookingIdForUpdate(bookingId).orElse(null);

        Show show = booking.getShow();
        CancelEligibility eligibility = evaluateCustomerCancelEligibility(
                booking,
                show,
                ticket,
                dbNow,
                appProperties.booking().cancelCutoffHours()
        );
        if (!eligibility.canCancel()) {
            if ("TICKET_NOT_ACTIVE".equals(eligibility.problemCode())) {
                throw new ConflictException(eligibility.problemCode(), eligibility.disabledReason());
            }
            throw new BadRequestException(eligibility.problemCode(), eligibility.disabledReason());
        }

        // Global lock order: 5. refunds + transition ticket/seats/booking/history/notification
        CancellationRefundResult refundResult = refundService.executeFullRefundForCancellation(
                booking,
                successPayment,
                booking.getUser(),
                cleanReason,
                dbNow
        );

        ticket.markVoided(dbNow);
        ticketRepository.saveAndFlush(ticket);

        List<Long> bookedShowSeatIds = lockedSeats.stream()
                .filter(ss -> ss.getStatus() == ShowSeatStatus.BOOKED)
                .map(ShowSeat::getId)
                .toList();
        if (!bookedShowSeatIds.isEmpty()) {
            showSeatRepository.releaseBookedShowSeatsByIds(bookedShowSeatIds);
        }

        booking.markCancelled(dbNow);
        bookingRepository.saveAndFlush(booking);

        bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                booking,
                BookingStatus.CONFIRMED.name(),
                BookingStatus.CANCELLED.name(),
                cleanReason,
                dbNow
        ));

        bookingNotificationOutbox.writeBookingCancelledInAppOutbox(
                booking.getId(),
                refundResult.refundAmount(),
                refundResult.refundStatus(),
                dbNow
        );

        return new CancelTxResult(
                new CancelBookingResponse(
                        booking.getId(),
                        BookingStatus.CANCELLED,
                        booking.getCancelledAt(),
                        refundResult.refundId(),
                        refundResult.refundRef(),
                        refundResult.refundMode(),
                        refundResult.refundStatus(),
                        refundResult.refundAmount()
                ),
                null,
                null,
                null,
                List.of()
        );
    }

    private CancelTxResult executeAdminOverrideCancelInTx(long actorAdminId, long bookingId, String cleanReason) {
        Instant dbNow = bookingRepository.selectDbNow();

        // Global lock order: 1. bookings
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new ConflictException("BOOKING_ALREADY_CANCELLED", "Booking is already cancelled");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.HOLD) {
            throw new ConflictException(
                    "BOOKING_NOT_CANCELLABLE",
                    "Booking in status " + booking.getStatus() + " cannot be cancelled"
            );
        }

        long showId = booking.getShow().getId();
        List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(bookingId);
        List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();

        // Global lock order: 2. show_seats ascending
        List<ShowSeat> lockedSeats = seatIds.isEmpty()
                ? List.of()
                : showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);

        if (booking.getStatus() == BookingStatus.HOLD) {
            long holdOwnerId = booking.getUser().getId();
            List<Long> showSeatIdsToRelease = new ArrayList<>();
            List<Long> releasedSeatIds = new ArrayList<>();
            for (ShowSeat ss : lockedSeats) {
                if (ss.getStatus() == ShowSeatStatus.HOLD && Objects.equals(ss.getHeldByUserId(), holdOwnerId)) {
                    showSeatIdsToRelease.add(ss.getId());
                    releasedSeatIds.add(ss.getSeat().getId());
                }
            }
            if (!showSeatIdsToRelease.isEmpty()) {
                showSeatRepository.releaseHeldShowSeatsByIds(showSeatIdsToRelease);
            }
            booking.markCancelled(dbNow);
            bookingRepository.saveAndFlush(booking);
            bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                    booking,
                    BookingStatus.HOLD.name(),
                    BookingStatus.CANCELLED.name(),
                    cleanReason,
                    dbNow
            ));
            auditService.record(
                    actorAdminId,
                    "ADMIN_BOOKING_CANCEL",
                    "BOOKING",
                    booking.getId(),
                    Map.of(
                            "bookingReference", booking.getBookingReference(),
                            "previousStatus", BookingStatus.HOLD.name(),
                            "reason", cleanReason,
                            "refundStatus", "NOT_APPLICABLE_ZERO_AMOUNT"
                    )
            );
            return new CancelTxResult(
                    new CancelBookingResponse(
                            booking.getId(),
                            BookingStatus.CANCELLED,
                            booking.getCancelledAt(),
                            null,
                            null,
                            PaymentMode.MOCK,
                            RefundService.NOT_APPLICABLE_ZERO_AMOUNT,
                            ZERO_MONEY
                    ),
                    showId,
                    holdOwnerId,
                    booking.getIdempotencyKey(),
                    List.copyOf(releasedSeatIds)
            );
        }

        // CONFIRMED override path: 3. tickets -> 4. payments -> 5. refunds
        Ticket ticket = ticketRepository.findByBookingIdForUpdate(bookingId).orElse(null);
        Payment successPayment = paymentRepository.findSuccessByBookingIdForUpdate(bookingId).orElse(null);

        if (ticket == null) {
            throw new ConflictException("TICKET_NOT_ISSUED", "Confirmed booking lacks an issued ticket");
        }
        if (ticket.getStatus() == TicketStatus.USED) {
            throw new BadRequestException("TICKET_ALREADY_USED", "Cannot cancel after ticket has been scanned/used");
        }
        if (ticket.getStatus() != TicketStatus.ACTIVE) {
            throw new ConflictException("TICKET_NOT_ACTIVE", "Ticket is not active (status=" + ticket.getStatus() + ")");
        }

        CancellationRefundResult refundResult = refundService.executeFullRefundForCancellation(
                booking,
                successPayment,
                booking.getUser(),
                cleanReason,
                dbNow
        );

        ticket.markVoided(dbNow);
        ticketRepository.saveAndFlush(ticket);

        List<Long> bookedShowSeatIds = lockedSeats.stream()
                .filter(ss -> ss.getStatus() == ShowSeatStatus.BOOKED)
                .map(ShowSeat::getId)
                .toList();
        if (!bookedShowSeatIds.isEmpty()) {
            showSeatRepository.releaseBookedShowSeatsByIds(bookedShowSeatIds);
        }

        booking.markCancelled(dbNow);
        bookingRepository.saveAndFlush(booking);

        bookingStatusHistoryRepository.saveAndFlush(new BookingStatusHistory(
                booking,
                BookingStatus.CONFIRMED.name(),
                BookingStatus.CANCELLED.name(),
                cleanReason,
                dbNow
        ));

        bookingNotificationOutbox.writeBookingCancelledInAppOutbox(
                booking.getId(),
                refundResult.refundAmount(),
                refundResult.refundStatus(),
                dbNow
        );

        Map<String, Object> auditDetails = new LinkedHashMap<>();
        auditDetails.put("bookingReference", booking.getBookingReference());
        auditDetails.put("previousStatus", BookingStatus.CONFIRMED.name());
        auditDetails.put("reason", cleanReason);
        auditDetails.put("refundStatus", refundResult.refundStatus());
        auditDetails.put("refundAmount", refundResult.refundAmount().toPlainString());
        if (refundResult.refundRef() != null) {
            auditDetails.put("refundRef", refundResult.refundRef());
        }
        auditService.record(actorAdminId, "ADMIN_BOOKING_CANCEL", "BOOKING", booking.getId(), auditDetails);

        return new CancelTxResult(
                new CancelBookingResponse(
                        booking.getId(),
                        BookingStatus.CANCELLED,
                        booking.getCancelledAt(),
                        refundResult.refundId(),
                        refundResult.refundRef(),
                        refundResult.refundMode(),
                        refundResult.refundStatus(),
                        refundResult.refundAmount()
                ),
                null,
                null,
                null,
                List.of()
        );
    }

    private void cleanRedisForHoldIfNeeded(CancelTxResult result) {
        if (result.holdShowId() == null || result.holdReleasedSeatIds().isEmpty()) {
            return;
        }
        String token = RedisKeys.holdValue(result.holdUserId(), result.holdIdempotencyKey());
        for (Long seatId : result.holdReleasedSeatIds()) {
            redisSeatLockService.compareAndDeleteQuietly(RedisKeys.holdSeat(result.holdShowId(), seatId), token);
        }
    }

    private static CancelEligibility evaluateCustomerCancelEligibility(
            Booking booking,
            Show show,
            Ticket ticket,
            Instant dbNow,
            int cancelCutoffHours
    ) {
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            return new CancelEligibility(
                    false,
                    "Booking is in " + booking.getStatus() + " status and cannot be cancelled",
                    "BOOKING_NOT_CONFIRMED"
            );
        }
        if (ticket == null) {
            return new CancelEligibility(false, "Ticket has not been issued", "TICKET_NOT_ACTIVE");
        }
        if (ticket.getStatus() == TicketStatus.USED) {
            return new CancelEligibility(
                    false,
                    "Cannot cancel after ticket has been scanned/used",
                    "TICKET_ALREADY_USED"
            );
        }
        if (ticket.getStatus() != TicketStatus.ACTIVE) {
            return new CancelEligibility(
                    false,
                    "Ticket is already " + ticket.getStatus(),
                    "TICKET_NOT_ACTIVE"
            );
        }
        if (!show.getScreen().getTheater().isAllowsCancellation()) {
            return new CancelEligibility(
                    false,
                    "Venue does not allow cancellation",
                    "CANCELLATION_NOT_ALLOWED"
            );
        }
        Duration remaining = Duration.between(dbNow, show.getStartAt());
        if (remaining.compareTo(Duration.ofHours(cancelCutoffHours)) < 0) {
            return new CancelEligibility(
                    false,
                    "Cancellation window closed (<" + cancelCutoffHours + " hours before showtime)",
                    "CANCELLATION_WINDOW_CLOSED"
            );
        }
        return new CancelEligibility(true, null, null);
    }

    private Map<Long, List<String>> loadSeatNumbersByBookingIds(List<Map<String, Object>> rawRows) {
        List<Long> bookingIds = rawRows.stream()
                .map(row -> ((Number) row.get("booking_id")).longValue())
                .toList();
        if (bookingIds.isEmpty()) {
            return Map.of();
        }
        List<BookingSeat> seatRows = bookingSeatRepository.findAllByBookingIdsOrderBySeatIdAsc(bookingIds);
        Map<Long, List<String>> grouped = new LinkedHashMap<>();
        for (BookingSeat bs : seatRows) {
            grouped.computeIfAbsent(bs.getId().getBookingId(), k -> new ArrayList<>())
                    .add(bs.getSeatNumberSnapshot());
        }
        return grouped;
    }

    private static String resolveEffectiveRefundStatus(
            BookingStatus bkStatus,
            String latestPaymentStatus,
            BigDecimal latestPaymentAmount,
            String latestRefundStatus
    ) {
        if (latestRefundStatus != null) {
            return latestRefundStatus;
        }
        if (bkStatus == BookingStatus.CANCELLED
                && "SUCCESS".equals(latestPaymentStatus)
                && latestPaymentAmount != null
                && latestPaymentAmount.compareTo(BigDecimal.ZERO) == 0) {
            return RefundService.NOT_APPLICABLE_ZERO_AMOUNT;
        }
        return null;
    }

    private static BookingTab parseTab(String raw) {
        if (!StringUtils.hasText(raw)) {
            return BookingTab.UPCOMING;
        }
        try {
            return BookingTab.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_BOOKING_TAB",
                    "tab must be one of UPCOMING, PAST, CANCELLED_AND_FAILED"
            );
        }
    }

    private static BookingStatus parseBookingStatus(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return BookingStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_BOOKING_STATUS", "Unsupported status filter: " + raw);
        }
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PAGINATION", "size must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    private static String sanitizeReason(String raw, String fallback) {
        if (!StringUtils.hasText(raw)) {
            return fallback;
        }
        String trimmed = raw.trim();
        return trimmed.length() > 255 ? trimmed.substring(0, 255) : trimmed;
    }

    private static String toLowerLikePattern(String search) {
        if (!StringUtils.hasText(search)) {
            return null;
        }
        String escaped = search.trim()
                .toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
