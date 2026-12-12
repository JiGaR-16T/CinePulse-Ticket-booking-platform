package com.cinepulse.experience;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * JPA entity mappings for V7 experience tables (Reminders, Support Tickets, Events, Loyalty, System Settings).
 */
final class ExperienceEntities {
    private ExperienceEntities() {
    }

    @Entity
    @Table(name = "movie_release_reminders")
    static class MovieReleaseReminder {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(name = "user_id", nullable = false)
        private Long userId;

        @Column(name = "movie_id", nullable = false)
        private Long movieId;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt;
    }

    @Entity
    @Table(name = "support_tickets")
    static class SupportTicket {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(name = "ticket_ref", nullable = false, unique = true, length = 32)
        private String ticketRef;

        @Column(name = "user_id", nullable = false)
        private Long userId;

        @Column(nullable = false, length = 40)
        private String category;

        @Column(nullable = false, length = 160)
        private String subject;

        @Column(nullable = false, columnDefinition = "text")
        private String message;

        @Column(nullable = false, length = 24)
        private String status;

        @Column(name = "admin_reply", columnDefinition = "text")
        private String adminReply;

        @Column(name = "assigned_admin_id")
        private Long assignedAdminId;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt;

        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;
    }

    @Entity
    @Table(name = "events")
    static class EventEntity {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(nullable = false, length = 180)
        private String title;

        @Column(nullable = false, length = 40)
        private String category;

        @Column(name = "city_id", nullable = false)
        private Long cityId;

        @Column(name = "venue_name", nullable = false, length = 160)
        private String venueName;

        @Column(name = "artist_name", length = 160)
        private String artistName;

        @Column(columnDefinition = "text")
        private String description;

        @Column(name = "poster_url", columnDefinition = "text")
        private String posterUrl;

        @Column(name = "event_date", nullable = false)
        private Instant eventDate;

        @Column(name = "base_price", nullable = false, precision = 10, scale = 2)
        private BigDecimal basePrice;

        @Column(name = "available_seats", nullable = false)
        private int availableSeats;

        @Column(name = "is_active", nullable = false)
        private boolean isActive;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt;
    }

    @Entity
    @Table(name = "event_bookings")
    static class EventBooking {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(name = "booking_ref", nullable = false, unique = true, length = 32)
        private String bookingRef;

        @Column(name = "event_id", nullable = false)
        private Long eventId;

        @Column(name = "user_id", nullable = false)
        private Long userId;

        @Column(nullable = false)
        private int quantity;

        @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
        private BigDecimal totalAmount;

        @Column(nullable = false, length = 24)
        private String status;

        @Column(name = "payment_mode", nullable = false, length = 24)
        private String paymentMode;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt;
    }

    @Entity
    @Table(name = "loyalty_accounts")
    static class LoyaltyAccount {
        @Id
        @Column(name = "user_id")
        private Long userId;

        @Column(name = "points_balance", nullable = false)
        private int pointsBalance;

        @Column(name = "lifetime_earned", nullable = false)
        private int lifetimeEarned;

        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;
    }

    @Entity
    @Table(name = "loyalty_transactions")
    static class LoyaltyTransaction {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(name = "user_id", nullable = false)
        private Long userId;

        @Column(name = "booking_id")
        private Long bookingId;

        @Column(name = "delta_points", nullable = false)
        private int deltaPoints;

        @Column(nullable = false, length = 160)
        private String reason;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt;
    }

    @Entity
    @Table(name = "system_settings")
    static class SystemSetting {
        @Id
        @Column(name = "setting_key", length = 80)
        private String settingKey;

        @Column(name = "setting_value", nullable = false, length = 240)
        private String settingValue;

        @Column(nullable = false, length = 240)
        private String description;

        @Column(name = "updated_by")
        private Long updatedBy;

        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;
    }
}
