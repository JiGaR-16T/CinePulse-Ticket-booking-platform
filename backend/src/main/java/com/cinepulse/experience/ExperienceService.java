package com.cinepulse.experience;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.experience.ExperienceDtos.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@Profile("!foundation-smoke")
public class ExperienceService {

    private static final Set<String> SUPPORT_CATEGORIES = Set.of("BOOKING", "PAYMENT_DEMO", "CANCELLATION", "ACCOUNT", "OTHER");
    private static final Set<String> SUPPORT_STATUSES = Set.of("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED");
    private static final Set<String> EVENT_CATEGORIES = Set.of("CONCERT", "COMEDY", "THEATRE", "SPORTS", "FESTIVAL");

    private final JdbcTemplate jdbc;

    public ExperienceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- Movie Release Reminders (Notify Me) ----

    @Transactional(readOnly = true)
    public List<ReleaseReminderDto> listReminders(long userId) {
        return jdbc.query(
                "SELECT movie_id, created_at FROM public.movie_release_reminders WHERE user_id = ? ORDER BY created_at DESC",
                (rs, i) -> new ReleaseReminderDto(rs.getLong("movie_id"), rs.getTimestamp("created_at").toInstant()),
                userId
        );
    }

    @Transactional
    public ReleaseReminderDto addReminder(long userId, long movieId) {
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM public.movies WHERE id = ? AND is_active = TRUE", Integer.class, movieId);
        if (exists == null || exists == 0) {
            throw new NotFoundException("MOVIE_NOT_FOUND", "Movie not found");
        }
        jdbc.update(
                "INSERT INTO public.movie_release_reminders (user_id, movie_id) VALUES (?, ?) ON CONFLICT (user_id, movie_id) DO NOTHING",
                userId, movieId
        );
        Timestamp ts = jdbc.queryForObject(
                "SELECT created_at FROM public.movie_release_reminders WHERE user_id = ? AND movie_id = ?",
                Timestamp.class, userId, movieId
        );
        return new ReleaseReminderDto(movieId, ts != null ? ts.toInstant() : Instant.now());
    }

    @Transactional
    public void removeReminder(long userId, long movieId) {
        jdbc.update("DELETE FROM public.movie_release_reminders WHERE user_id = ? AND movie_id = ?", userId, movieId);
    }

    // ---- Support Tickets ----

    @Transactional(readOnly = true)
    public List<SupportTicketDto> listMySupportTickets(long userId) {
        return jdbc.query(
                """
                SELECT st.id, st.ticket_ref, st.user_id, u.email AS user_email, st.category,
                       st.subject, st.message, st.status, st.admin_reply, st.created_at, st.updated_at
                FROM public.support_tickets st
                JOIN public.users u ON u.id = st.user_id
                WHERE st.user_id = ?
                ORDER BY st.created_at DESC
                """,
                (rs, i) -> mapSupportTicket(rs),
                userId
        );
    }

    @Transactional
    public SupportTicketDto createSupportTicket(long userId, CreateSupportTicketRequest req) {
        String category = req.category().trim().toUpperCase();
        if (!SUPPORT_CATEGORIES.contains(category)) {
            throw new BadRequestException("INVALID_CATEGORY", "Unsupported support ticket category");
        }
        String ref = "SUP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        Long id = jdbc.queryForObject(
                """
                INSERT INTO public.support_tickets (ticket_ref, user_id, category, subject, message, status)
                VALUES (?, ?, ?, ?, ?, 'OPEN')
                RETURNING id
                """,
                Long.class,
                ref, userId, category, req.subject().trim(), req.message().trim()
        );
        return getSupportTicketById(id);
    }

    @Transactional(readOnly = true)
    public List<SupportTicketDto> listAllSupportTickets(String statusFilter) {
        if (statusFilter != null && !statusFilter.isBlank()) {
            String st = statusFilter.trim().toUpperCase();
            if (!SUPPORT_STATUSES.contains(st)) {
                throw new BadRequestException("INVALID_STATUS", "Invalid support status");
            }
            return jdbc.query(
                    """
                    SELECT st.id, st.ticket_ref, st.user_id, u.email AS user_email, st.category,
                           st.subject, st.message, st.status, st.admin_reply, st.created_at, st.updated_at
                    FROM public.support_tickets st
                    JOIN public.users u ON u.id = st.user_id
                    WHERE st.status = ?
                    ORDER BY st.created_at DESC
                    """,
                    (rs, i) -> mapSupportTicket(rs),
                    st
            );
        }
        return jdbc.query(
                """
                SELECT st.id, st.ticket_ref, st.user_id, u.email AS user_email, st.category,
                       st.subject, st.message, st.status, st.admin_reply, st.created_at, st.updated_at
                FROM public.support_tickets st
                JOIN public.users u ON u.id = st.user_id
                ORDER BY st.created_at DESC
                """,
                (rs, i) -> mapSupportTicket(rs)
        );
    }

    @Transactional
    public SupportTicketDto updateSupportTicket(long ticketId, long adminId, UpdateSupportTicketRequest req) {
        String st = req.status().trim().toUpperCase();
        if (!SUPPORT_STATUSES.contains(st)) {
            throw new BadRequestException("INVALID_STATUS", "Invalid support status");
        }
        int updated = jdbc.update(
                """
                UPDATE public.support_tickets
                SET status = ?, admin_reply = ?, assigned_admin_id = ?, updated_at = NOW()
                WHERE id = ?
                """,
                st,
                req.adminReply() != null && !req.adminReply().isBlank() ? req.adminReply().trim() : null,
                adminId,
                ticketId
        );
        if (updated == 0) {
            throw new NotFoundException("TICKET_NOT_FOUND", "Support ticket not found");
        }
        return getSupportTicketById(ticketId);
    }

    private SupportTicketDto getSupportTicketById(long id) {
        return jdbc.queryForObject(
                """
                SELECT st.id, st.ticket_ref, st.user_id, u.email AS user_email, st.category,
                       st.subject, st.message, st.status, st.admin_reply, st.created_at, st.updated_at
                FROM public.support_tickets st
                JOIN public.users u ON u.id = st.user_id
                WHERE st.id = ?
                """,
                (rs, i) -> mapSupportTicket(rs),
                id
        );
    }

    private static SupportTicketDto mapSupportTicket(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SupportTicketDto(
                rs.getLong("id"),
                rs.getString("ticket_ref"),
                rs.getLong("user_id"),
                rs.getString("user_email"),
                rs.getString("category"),
                rs.getString("subject"),
                rs.getString("message"),
                rs.getString("status"),
                rs.getString("admin_reply"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }

    // ---- Events & Live Entertainment ----

    @Transactional(readOnly = true)
    public List<EventDto> listPublicEvents(Long cityId, String category) {
        StringBuilder sql = new StringBuilder("""
                SELECT e.id, e.title, e.category, e.city_id, c.name AS city_name, e.venue_name,
                       e.artist_name, e.description, e.poster_url, e.event_date, e.base_price,
                       e.available_seats, e.is_active
                FROM public.events e
                JOIN public.cities c ON c.id = e.city_id
                WHERE e.is_active = TRUE AND e.event_date > NOW()
                """);
        java.util.ArrayList<Object> params = new java.util.ArrayList<>();
        if (cityId != null && cityId > 0) {
            sql.append(" AND e.city_id = ? ");
            params.add(cityId);
        }
        if (category != null && !category.isBlank()) {
            sql.append(" AND e.category = ? ");
            params.add(category.trim().toUpperCase());
        }
        sql.append(" ORDER BY e.event_date ASC ");
        return jdbc.query(sql.toString(), (rs, i) -> mapEvent(rs), params.toArray());
    }

    @Transactional(readOnly = true)
    public EventDto getPublicEvent(long id) {
        List<EventDto> list = jdbc.query(
                """
                SELECT e.id, e.title, e.category, e.city_id, c.name AS city_name, e.venue_name,
                       e.artist_name, e.description, e.poster_url, e.event_date, e.base_price,
                       e.available_seats, e.is_active
                FROM public.events e
                JOIN public.cities c ON c.id = e.city_id
                WHERE e.id = ? AND e.is_active = TRUE
                """,
                (rs, i) -> mapEvent(rs),
                id
        );
        if (list.isEmpty()) {
            throw new NotFoundException("EVENT_NOT_FOUND", "Event not found");
        }
        return list.getFirst();
    }

    @Transactional
    public EventBookingDto bookEvent(long userId, long eventId, int quantity) {
        EventDto event = jdbc.query(
                """
                SELECT e.id, e.title, e.category, e.city_id, c.name AS city_name, e.venue_name,
                       e.artist_name, e.description, e.poster_url, e.event_date, e.base_price,
                       e.available_seats, e.is_active
                FROM public.events e
                JOIN public.cities c ON c.id = e.city_id
                WHERE e.id = ? AND e.is_active = TRUE
                FOR UPDATE OF e
                """,
                (rs, i) -> mapEvent(rs),
                eventId
        ).stream().findFirst().orElseThrow(() -> new NotFoundException("EVENT_NOT_FOUND", "Event not found"));

        if (!event.eventDate().isAfter(Instant.now())) {
            throw new ConflictException("EVENT_STARTED", "Event has already started");
        }
        if (event.availableSeats() < quantity) {
            throw new ConflictException("EVENT_SOLD_OUT", "Not enough seats available for this event");
        }

        jdbc.update("UPDATE public.events SET available_seats = available_seats - ? WHERE id = ?", quantity, eventId);
        BigDecimal total = event.basePrice().multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
        String ref = "EVT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();

        Long bookingId = jdbc.queryForObject(
                """
                INSERT INTO public.event_bookings (booking_ref, event_id, user_id, quantity, total_amount, status, payment_mode)
                VALUES (?, ?, ?, ?, ?, 'CONFIRMED', 'MOCK')
                RETURNING id
                """,
                Long.class,
                ref, eventId, userId, quantity, total
        );

        // Award demo loyalty points (5 pts per ₹100)
        int earned = total.divide(BigDecimal.valueOf(100), 0, RoundingMode.FLOOR).intValue() * 5;
        if (earned > 0) {
            awardLoyaltyPoints(userId, null, earned, "Event booking " + ref + " (Demo)");
        }

        return jdbc.queryForObject(
                """
                SELECT eb.id, eb.booking_ref, eb.event_id, e.title AS event_title, e.venue_name,
                       e.event_date, eb.quantity, eb.total_amount, eb.status, eb.payment_mode, eb.created_at
                FROM public.event_bookings eb
                JOIN public.events e ON e.id = eb.event_id
                WHERE eb.id = ?
                """,
                (rs, i) -> new EventBookingDto(
                        rs.getLong("id"),
                        rs.getString("booking_ref"),
                        rs.getLong("event_id"),
                        rs.getString("event_title"),
                        rs.getString("venue_name"),
                        rs.getTimestamp("event_date").toInstant(),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("total_amount"),
                        rs.getString("status"),
                        rs.getString("payment_mode"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                bookingId
        );
    }

    @Transactional(readOnly = true)
    public List<EventBookingDto> listMyEventBookings(long userId) {
        return jdbc.query(
                """
                SELECT eb.id, eb.booking_ref, eb.event_id, e.title AS event_title, e.venue_name,
                       e.event_date, eb.quantity, eb.total_amount, eb.status, eb.payment_mode, eb.created_at
                FROM public.event_bookings eb
                JOIN public.events e ON e.id = eb.event_id
                WHERE eb.user_id = ?
                ORDER BY eb.created_at DESC
                """,
                (rs, i) -> new EventBookingDto(
                        rs.getLong("id"),
                        rs.getString("booking_ref"),
                        rs.getLong("event_id"),
                        rs.getString("event_title"),
                        rs.getString("venue_name"),
                        rs.getTimestamp("event_date").toInstant(),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("total_amount"),
                        rs.getString("status"),
                        rs.getString("payment_mode"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                userId
        );
    }

    @Transactional(readOnly = true)
    public List<EventDto> listAdminEvents() {
        return jdbc.query(
                """
                SELECT e.id, e.title, e.category, e.city_id, c.name AS city_name, e.venue_name,
                       e.artist_name, e.description, e.poster_url, e.event_date, e.base_price,
                       e.available_seats, e.is_active
                FROM public.events e
                JOIN public.cities c ON c.id = e.city_id
                ORDER BY e.event_date DESC
                """,
                (rs, i) -> mapEvent(rs)
        );
    }

    @Transactional
    public EventDto createAdminEvent(AdminEventRequest req) {
        String cat = req.category().trim().toUpperCase();
        if (!EVENT_CATEGORIES.contains(cat)) {
            throw new BadRequestException("INVALID_CATEGORY", "Unsupported event category");
        }
        Long id = jdbc.queryForObject(
                """
                INSERT INTO public.events (title, category, city_id, venue_name, artist_name, description, poster_url, event_date, base_price, available_seats, is_active)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                req.title().trim(), cat, req.cityId(), req.venueName().trim(),
                req.artistName(), req.description(), req.posterUrl(),
                Timestamp.from(req.eventDate()), req.basePrice().setScale(2, RoundingMode.HALF_UP),
                req.availableSeats(), req.isActive()
        );
        return jdbc.queryForObject(
                """
                SELECT e.id, e.title, e.category, e.city_id, c.name AS city_name, e.venue_name,
                       e.artist_name, e.description, e.poster_url, e.event_date, e.base_price,
                       e.available_seats, e.is_active
                FROM public.events e
                JOIN public.cities c ON c.id = e.city_id
                WHERE e.id = ?
                """,
                (rs, i) -> mapEvent(rs),
                id
        );
    }

    @Transactional
    public EventDto updateAdminEvent(long id, AdminEventRequest req) {
        String cat = req.category().trim().toUpperCase();
        if (!EVENT_CATEGORIES.contains(cat)) {
            throw new BadRequestException("INVALID_CATEGORY", "Unsupported event category");
        }
        int updated = jdbc.update(
                """
                UPDATE public.events
                SET title = ?, category = ?, city_id = ?, venue_name = ?, artist_name = ?,
                    description = ?, poster_url = ?, event_date = ?, base_price = ?,
                    available_seats = ?, is_active = ?
                WHERE id = ?
                """,
                req.title().trim(), cat, req.cityId(), req.venueName().trim(),
                req.artistName(), req.description(), req.posterUrl(),
                Timestamp.from(req.eventDate()), req.basePrice().setScale(2, RoundingMode.HALF_UP),
                req.availableSeats(), req.isActive(), id
        );
        if (updated == 0) {
            throw new NotFoundException("EVENT_NOT_FOUND", "Event not found");
        }
        return jdbc.queryForObject(
                """
                SELECT e.id, e.title, e.category, e.city_id, c.name AS city_name, e.venue_name,
                       e.artist_name, e.description, e.poster_url, e.event_date, e.base_price,
                       e.available_seats, e.is_active
                FROM public.events e
                JOIN public.cities c ON c.id = e.city_id
                WHERE e.id = ?
                """,
                (rs, i) -> mapEvent(rs),
                id
        );
    }

    @Transactional
    public void deactivateAdminEvent(long id) {
        int updated = jdbc.update("UPDATE public.events SET is_active = FALSE WHERE id = ?", id);
        if (updated == 0) {
            throw new NotFoundException("EVENT_NOT_FOUND", "Event not found");
        }
    }

    private static EventDto mapEvent(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new EventDto(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("category"),
                rs.getLong("city_id"),
                rs.getString("city_name"),
                rs.getString("venue_name"),
                rs.getString("artist_name"),
                rs.getString("description"),
                rs.getString("poster_url"),
                rs.getTimestamp("event_date").toInstant(),
                rs.getBigDecimal("base_price"),
                rs.getInt("available_seats"),
                rs.getBoolean("is_active")
        );
    }

    // ---- Loyalty (Demo) ----

    @Transactional
    public void awardLoyaltyPoints(long userId, Long bookingId, int points, String reason) {
        if (points <= 0) return;
        jdbc.update(
                """
                INSERT INTO public.loyalty_accounts (user_id, points_balance, lifetime_earned, updated_at)
                VALUES (?, ?, ?, NOW())
                ON CONFLICT (user_id) DO UPDATE
                SET points_balance = public.loyalty_accounts.points_balance + EXCLUDED.points_balance,
                    lifetime_earned = public.loyalty_accounts.lifetime_earned + EXCLUDED.lifetime_earned,
                    updated_at = NOW()
                """,
                userId, points, points
        );
        jdbc.update(
                "INSERT INTO public.loyalty_transactions (user_id, booking_id, delta_points, reason) VALUES (?, ?, ?, ?)",
                userId, bookingId, points, reason
        );
    }

    @Transactional(readOnly = true)
    public LoyaltySummaryDto getMyLoyalty(long userId) {
        List<int[]> account = jdbc.query(
                "SELECT points_balance, lifetime_earned FROM public.loyalty_accounts WHERE user_id = ?",
                (rs, i) -> new int[]{rs.getInt("points_balance"), rs.getInt("lifetime_earned")},
                userId
        );
        int balance = account.isEmpty() ? 0 : account.getFirst()[0];
        int lifetime = account.isEmpty() ? 0 : account.getFirst()[1];
        List<LoyaltyTransactionDto> txs = jdbc.query(
                """
                SELECT id, booking_id, delta_points, reason, created_at
                FROM public.loyalty_transactions
                WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT 20
                """,
                (rs, i) -> new LoyaltyTransactionDto(
                        rs.getLong("id"),
                        rs.getObject("booking_id") != null ? rs.getLong("booking_id") : null,
                        rs.getInt("delta_points"),
                        rs.getString("reason"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                userId
        );
        return new LoyaltySummaryDto(balance, lifetime, true, txs);
    }

    // ---- System Settings ----

    @Transactional(readOnly = true)
    public List<SystemSettingDto> listSystemSettings() {
        return jdbc.query(
                "SELECT setting_key, setting_value, description, updated_at FROM public.system_settings ORDER BY setting_key ASC",
                (rs, i) -> new SystemSettingDto(
                        rs.getString("setting_key"),
                        rs.getString("setting_value"),
                        rs.getString("description"),
                        rs.getTimestamp("updated_at").toInstant()
                )
        );
    }

    @Transactional
    public SystemSettingDto updateSystemSetting(String key, long adminId, String value) {
        int updated = jdbc.update(
                "UPDATE public.system_settings SET setting_value = ?, updated_by = ?, updated_at = NOW() WHERE setting_key = ?",
                value.trim(), adminId, key.trim()
        );
        if (updated == 0) {
            throw new NotFoundException("SETTING_NOT_FOUND", "Setting key not found: " + key);
        }
        return jdbc.queryForObject(
                "SELECT setting_key, setting_value, description, updated_at FROM public.system_settings WHERE setting_key = ?",
                (rs, i) -> new SystemSettingDto(
                        rs.getString("setting_key"),
                        rs.getString("setting_value"),
                        rs.getString("description"),
                        rs.getTimestamp("updated_at").toInstant()
                ),
                key.trim()
        );
    }
}
