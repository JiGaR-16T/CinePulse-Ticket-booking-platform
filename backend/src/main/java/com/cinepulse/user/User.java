package com.cinepulse.user;

import com.cinepulse.common.TicketDeliveryMode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * User account entity mapped to {@code public.users}.
 * Per V1 grants, {@code cinepulse_app} has no direct INSERT/DELETE and cannot UPDATE
 * {@code role_id}, {@code email}, or {@code created_at}.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false, insertable = false, updatable = false)
    private Role role;

    @Column(name = "name", nullable = false, length = 120, insertable = false)
    private String name;

    @Column(name = "email", nullable = false, unique = true, length = 255, insertable = false, updatable = false)
    private String email;

    @Column(name = "password", nullable = false, length = 255, insertable = false)
    private String password;

    @Column(name = "phone", length = 20, insertable = false)
    private String phone;

    @Column(name = "whatsapp_number", length = 20, insertable = false)
    private String whatsappNumber;

    @Column(name = "whatsapp_opt_in", nullable = false, insertable = false)
    private boolean whatsappOptIn;

    @Column(name = "whatsapp_opted_in_at", insertable = false)
    private Instant whatsappOptedInAt;

    @Column(name = "whatsapp_consent_source", length = 64, insertable = false)
    private String whatsappConsentSource;

    @Enumerated(EnumType.STRING)
    @Column(name = "ticket_mode", nullable = false, length = 24, insertable = false)
    private TicketDeliveryMode ticketMode;

    @Column(name = "fb_preference", nullable = false, insertable = false)
    private boolean fbPreference;

    @Column(name = "is_active", nullable = false, insertable = false)
    private boolean active;

    @Column(name = "authz_version", nullable = false, insertable = false)
    private Long authzVersion;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false)
    private Instant updatedAt;

    protected User() {
    }

    public Long getId() {
        return id;
    }

    public Role getRole() {
        return role;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPassword() {
        return password;
    }

    public String getPhone() {
        return phone;
    }

    public String getWhatsappNumber() {
        return whatsappNumber;
    }

    public boolean isWhatsappOptIn() {
        return whatsappOptIn;
    }

    public Instant getWhatsappOptedInAt() {
        return whatsappOptedInAt;
    }

    public String getWhatsappConsentSource() {
        return whatsappConsentSource;
    }

    public TicketDeliveryMode getTicketMode() {
        return ticketMode;
    }

    public boolean isFbPreference() {
        return fbPreference;
    }

    public boolean isActive() {
        return active;
    }

    public Long getAuthzVersion() {
        return authzVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
