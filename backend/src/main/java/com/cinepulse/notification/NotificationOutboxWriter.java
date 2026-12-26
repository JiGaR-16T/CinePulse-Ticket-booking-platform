package com.cinepulse.notification;

import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.config.AppProperties;
import com.cinepulse.user.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Transactional outbox writer inserting immutable {@code IN_APP} and {@code WHATSAPP} confirmation
 * records inside the booking confirmation transaction using strict database entity rendering and
 * Section 9.5.3 template formatting (never inserting URLs, QR payloads, secrets, or MOCK HTTP attempts).
 */
@Service
@Profile("!foundation-smoke")
class NotificationOutboxWriter implements BookingNotificationOutbox {

    private static final DateTimeFormatter LOCAL_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter LOCAL_TIME_FORMAT =
            DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private static final String MOCK_PREVIEW_LABEL = "Demo WhatsApp Preview \u2014 Not Externally Delivered";

    private static final String BOOKING_CONTEXT_SQL = """
            SELECT b.id AS booking_id,
                   b.booking_reference,
                   b.total_price,
                   u.id AS user_id,
                   u.name AS user_name,
                   u.whatsapp_number,
                   m.title AS movie_title,
                   t.name AS theater_name,
                   c.name AS city_name,
                   t.timezone AS theater_timezone,
                   sh.start_at
            FROM public.bookings b
            INNER JOIN public.users u ON u.id = b.user_id
            INNER JOIN public.shows sh ON sh.id = b.show_id
            INNER JOIN public.movies m ON m.id = sh.movie_id
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            INNER JOIN public.cities c ON c.id = t.city_id
            WHERE b.id = ?
            """;

    private static final String BOOKING_SEATS_SQL = """
            SELECT seat_number_snapshot
            FROM public.booking_seats
            WHERE booking_id = ?
            ORDER BY seat_id ASC
            """;

    private static final String INSERT_OUTBOX_SQL = """
            INSERT INTO public.notifications (
                user_id, booking_id, event_type, channel, delivery_mode, destination_masked,
                template_name, rendered_message, idempotency_key, in_app_read, status,
                is_auto_retry_safe, created_at, updated_at, delivered_at
            )
            VALUES (?, ?, 'BOOKING_CONFIRMED', ?, ?, ?, ?, ?, ?, FALSE, ?, FALSE, ?, ?, ?)
            ON CONFLICT (idempotency_key) DO NOTHING
            """;

    private static final String INSERT_CANCELLED_IN_APP_SQL = """
            INSERT INTO public.notifications (
                user_id, booking_id, event_type, channel, delivery_mode, destination_masked,
                template_name, rendered_message, idempotency_key, in_app_read, status,
                is_auto_retry_safe, created_at, updated_at, delivered_at
            )
            VALUES (?, ?, 'BOOKING_CANCELLED', 'IN_APP', 'MOCK', NULL, NULL, ?, ?, FALSE, 'DELIVERED', FALSE, ?, ?, ?)
            ON CONFLICT (idempotency_key) DO NOTHING
            """;

    private static final String SELECT_WHATSAPP_ROW_SQL = """
            SELECT id, status
            FROM public.notifications
            WHERE idempotency_key = ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;
    private final ApplicationEventPublisher eventPublisher;
    private final FirebasePushDispatcher firebasePushDispatcher;

    NotificationOutboxWriter(JdbcTemplate jdbcTemplate, AppProperties appProperties) {
        this(jdbcTemplate, appProperties, null, null);
    }

    @Autowired
    NotificationOutboxWriter(
            JdbcTemplate jdbcTemplate,
            AppProperties appProperties,
            ApplicationEventPublisher eventPublisher,
            FirebasePushDispatcher firebasePushDispatcher
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
        this.eventPublisher = eventPublisher;
        this.firebasePushDispatcher = firebasePushDispatcher;
    }

    private record BookingTemplateContext(
            long bookingId,
            String bookingReference,
            BigDecimal totalPrice,
            long userId,
            String customerName,
            String whatsappNumber,
            String movieTitle,
            String theaterName,
            String cityName,
            String theaterTimezone,
            Instant showStartAt
    ) {
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public OutboxResult writeBookingConfirmedOutbox(long bookingId, Instant confirmedAt) {
        BookingTemplateContext ctx = loadBookingContext(bookingId);
        List<String> seatLabels = jdbcTemplate.queryForList(BOOKING_SEATS_SQL, String.class, bookingId);
        String seatsText = String.join(", ", seatLabels);

        ZoneId zoneId = ZoneId.of(ctx.theaterTimezone());
        ZonedDateTime localStart = ctx.showStartAt().atZone(zoneId);
        String localDate = LOCAL_DATE_FORMAT.format(localStart);
        String localTime = LOCAL_TIME_FORMAT.format(localStart);
        String amountFormatted = ctx.totalPrice().setScale(2, RoundingMode.HALF_UP).toPlainString();

        WhatsAppMode whatsappMode = resolveWhatsappMode();
        NotificationStatus whatsappStatus = whatsappMode == WhatsAppMode.MOCK
                ? NotificationStatus.MOCK_GENERATED
                : NotificationStatus.QUEUED;

        String inAppMessage = renderInAppMessage(ctx, localDate, localTime, seatsText, amountFormatted);
        String baseWhatsappMessage = renderWhatsAppTemplate(
                ctx.customerName(),
                ctx.movieTitle(),
                ctx.theaterName(),
                localDate,
                localTime,
                seatsText,
                ctx.bookingReference(),
                amountFormatted
        );
        String whatsappMessage = whatsappMode == WhatsAppMode.MOCK
                ? baseWhatsappMessage + "\n\n" + MOCK_PREVIEW_LABEL
                : baseWhatsappMessage;

        String inAppKey = "BOOKING_CONFIRMED:" + bookingId + ":IN_APP";
        String whatsappKey = "BOOKING_CONFIRMED:" + bookingId + ":WHATSAPP";

        Timestamp nowTs = Timestamp.from(confirmedAt);
        jdbcTemplate.update(
                INSERT_OUTBOX_SQL,
                new Object[]{
                        ctx.userId(),
                        bookingId,
                        NotificationChannel.IN_APP.name(),
                        WhatsAppMode.MOCK.name(),
                        null,
                        null,
                        inAppMessage,
                        inAppKey,
                        NotificationStatus.DELIVERED.name(),
                        nowTs,
                        nowTs,
                        nowTs
                },
                new int[]{
                        Types.BIGINT,
                        Types.BIGINT,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.TIMESTAMP,
                        Types.TIMESTAMP,
                        Types.TIMESTAMP
                }
        );

        String maskedDestination = UserService.maskWhatsappNumber(ctx.whatsappNumber());
        int insertedWhatsapp = jdbcTemplate.update(
                INSERT_OUTBOX_SQL,
                new Object[]{
                        ctx.userId(),
                        bookingId,
                        NotificationChannel.WHATSAPP.name(),
                        whatsappMode.name(),
                        maskedDestination,
                        appProperties.whatsapp().templateName(),
                        whatsappMessage,
                        whatsappKey,
                        whatsappStatus.name(),
                        nowTs,
                        nowTs,
                        null
                },
                new int[]{
                        Types.BIGINT,
                        Types.BIGINT,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.TIMESTAMP,
                        Types.TIMESTAMP,
                        Types.TIMESTAMP
                }
        );

        var row = jdbcTemplate.queryForMap(SELECT_WHATSAPP_ROW_SQL, whatsappKey);
        long notificationId = ((Number) row.get("id")).longValue();
        NotificationStatus persistedStatus = NotificationStatus.valueOf((String) row.get("status"));
        if (insertedWhatsapp > 0
                && whatsappMode == WhatsAppMode.TEST
                && persistedStatus == NotificationStatus.QUEUED
                && eventPublisher != null) {
            eventPublisher.publishEvent(new NotificationQueuedEvent(notificationId, bookingId, whatsappMode));
        }
        FirebasePushDispatcher.PushNotificationEvent pushEvent =
                new FirebasePushDispatcher.PushNotificationEvent(
                        ctx.userId(),
                        bookingId,
                        "BOOKING_CONFIRMED",
                        "Booking Confirmed! \uD83C\uDFAC",
                        "Your booking for " + ctx.movieTitle() + " at " + ctx.theaterName()
                                + ", " + ctx.cityName() + " has been confirmed.",
                        ctx.bookingReference(),
                        ctx.movieTitle(),
                        ctx.theaterName(),
                        "/bookings/" + bookingId + "/confirmation"
                );
        if (firebasePushDispatcher != null) {
            firebasePushDispatcher.enqueueBookingOutbox(pushEvent);
        }
        if (eventPublisher != null) {
            eventPublisher.publishEvent(pushEvent);
        }
        return new OutboxResult(whatsappMode, persistedStatus);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void writeBookingCancelledInAppOutbox(
            long bookingId,
            BigDecimal refundAmount,
            String refundStatus,
            Instant cancelledAt
    ) {
        BookingTemplateContext ctx = loadBookingContext(bookingId);
        ZoneId zoneId = ZoneId.of(ctx.theaterTimezone());
        ZonedDateTime localStart = ctx.showStartAt().atZone(zoneId);
        String localDate = LOCAL_DATE_FORMAT.format(localStart);
        String localTime = LOCAL_TIME_FORMAT.format(localStart);
        String refundSummary = switch (refundStatus) {
            case "NOT_APPLICABLE_ZERO_AMOUNT" -> "No refund required (\u20B90.00 paid).";
            case "FAILED" -> "Simulated MOCK refund of \u20B9"
                    + refundAmount.setScale(2, RoundingMode.HALF_UP).toPlainString()
                    + " failed and requires admin retry.";
            default -> "Simulated MOCK refund of \u20B9"
                    + refundAmount.setScale(2, RoundingMode.HALF_UP).toPlainString()
                    + " processed.";
        };
        String message = "Booking " + ctx.bookingReference() + " for " + ctx.movieTitle()
                + " at " + ctx.theaterName() + " (" + localDate + " " + localTime
                + ") has been cancelled. " + refundSummary;
        String idempotencyKey = "BOOKING_CANCELLED:" + bookingId + ":IN_APP";
        Timestamp nowTs = Timestamp.from(cancelledAt);
        jdbcTemplate.update(
                INSERT_CANCELLED_IN_APP_SQL,
                new Object[]{
                        ctx.userId(),
                        bookingId,
                        message,
                        idempotencyKey,
                        nowTs,
                        nowTs,
                        nowTs
                },
                new int[]{
                        Types.BIGINT,
                        Types.BIGINT,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.TIMESTAMP,
                        Types.TIMESTAMP,
                        Types.TIMESTAMP
                }
        );
        if (eventPublisher != null) {
            eventPublisher.publishEvent(new FirebasePushDispatcher.PushNotificationEvent(
                    ctx.userId(),
                    bookingId,
                    "BOOKING_CANCELLED",
                    "Booking Cancelled: " + ctx.movieTitle(),
                    message,
                    ctx.bookingReference()
            ));
        }
    }

    List<String> loadTemplateVariables(long bookingId) {
        BookingTemplateContext ctx = loadBookingContext(bookingId);
        List<String> seatLabels = jdbcTemplate.queryForList(BOOKING_SEATS_SQL, String.class, bookingId);
        String seatsText = String.join(", ", seatLabels);

        ZoneId zoneId = ZoneId.of(ctx.theaterTimezone());
        ZonedDateTime localStart = ctx.showStartAt().atZone(zoneId);
        String localDate = LOCAL_DATE_FORMAT.format(localStart);
        String localTime = LOCAL_TIME_FORMAT.format(localStart);
        String amountFormatted = ctx.totalPrice().setScale(2, RoundingMode.HALF_UP).toPlainString();

        String activeTemplate = appProperties.whatsapp().templateName();
        if ("booking_confirmation".equalsIgnoreCase(activeTemplate == null ? "" : activeTemplate.trim())) {
            // Approved Meta Utility template "booking_confirmation": name, movie, cinema, date/time, seats, booking ID
            return List.of(
                    ctx.customerName(),
                    ctx.movieTitle(),
                    ctx.theaterName(),
                    localDate + " " + localTime,
                    seatsText,
                    ctx.bookingReference()
            );
        }

        return List.of(
                ctx.customerName(),
                ctx.movieTitle(),
                ctx.theaterName(),
                localDate,
                localTime,
                seatsText,
                ctx.bookingReference(),
                amountFormatted
        );
    }

    private BookingTemplateContext loadBookingContext(long bookingId) {
        List<BookingTemplateContext> rows = jdbcTemplate.query(
                BOOKING_CONTEXT_SQL,
                (rs, rowNum) -> new BookingTemplateContext(
                        rs.getLong("booking_id"),
                        rs.getString("booking_reference"),
                        rs.getBigDecimal("total_price"),
                        rs.getLong("user_id"),
                        rs.getString("user_name"),
                        rs.getString("whatsapp_number"),
                        rs.getString("movie_title"),
                        rs.getString("theater_name"),
                        rs.getString("city_name"),
                        rs.getString("theater_timezone"),
                        rs.getTimestamp("start_at").toInstant()
                ),
                bookingId
        );
        if (rows.isEmpty()) {
            throw new IllegalStateException("Booking not found for outbox rendering: " + bookingId);
        }
        return rows.getFirst();
    }

    private WhatsAppMode resolveWhatsappMode() {
        String raw = appProperties.whatsapp().mode();
        if (raw == null) {
            return WhatsAppMode.MOCK;
        }
        WhatsAppMode parsed = WhatsAppMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        if (parsed == WhatsAppMode.LIVE) {
            throw new IllegalStateException("WHATSAPP_MODE=LIVE is permanently prohibited");
        }
        return parsed;
    }

    static String renderWhatsAppTemplate(
            String customerName,
            String movieTitle,
            String theaterName,
            String localDate,
            String localTime,
            String seatLabels,
            String bookingReference,
            String amountFormatted
    ) {
        return "\uD83C\uDF89 Your CinePulse movie booking is confirmed!\n\n"
                + "Hello " + customerName + ",\n\n"
                + "Your movie tickets have been successfully booked.\n\n"
                + "\uD83C\uDFAC Movie: " + movieTitle + "\n"
                + "\uD83C\uDFE2 Theatre: " + theaterName + "\n"
                + "\uD83D\uDCC5 Date: " + localDate + "\n"
                + "\uD83D\uDD52 Showtime: " + localTime + "\n"
                + "\uD83D\uDCBA Seats: " + seatLabels + "\n"
                + "\uD83C\uDF9F\uFE0F Booking ID: " + bookingReference + "\n"
                + "\uD83D\uDCB0 Amount: \u20B9" + amountFormatted + "\n\n"
                + "Payment: Demo Payment \u2013 No real money charged.\n\n"
                + "Your digital ticket is ready. Open the CinePulse application and visit My Bookings to view your ticket.\n\n"
                + "Enjoy your movie! \uD83C\uDF7F";
    }

    static String renderInAppMessage(
            BookingTemplateContext ctx,
            String localDate,
            String localTime,
            String seatsText,
            String amountFormatted
    ) {
        return "Booking " + ctx.bookingReference() + " confirmed for " + ctx.movieTitle()
                + " at " + ctx.theaterName() + " on " + localDate + " " + localTime
                + " (Seats: " + seatsText + ", Amount: \u20B9" + amountFormatted
                + ", Demo Payment \u2013 No real money charged). Visit My Bookings to view your ticket.";
    }
}
