package com.cinepulse.ticket;

import com.cinepulse.booking.Booking;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.user.User;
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
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Ticket / QR pass entity mapped to {@code public.tickets}.
 * Identity and cryptographic columns are non-updatable per V1 Group C grants.
 */
@Entity
@Table(name = "tickets")
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false, unique = true, updatable = false)
    private Booking booking;

    @Column(name = "ticket_code", nullable = false, unique = true, length = 32, updatable = false)
    private String ticketCode;

    @Column(name = "qr_nonce", nullable = false, length = 32, updatable = false)
    private String qrNonce;

    @Column(name = "key_version", nullable = false, updatable = false)
    private Integer keyVersion;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "qr_token_hash", nullable = false, unique = true, length = 64, updatable = false)
    private String qrTokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_mode", nullable = false, length = 24, updatable = false)
    private TicketDeliveryMode deliveryMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private TicketStatus status;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "scanned_at")
    private Instant scannedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "scanned_by_user_id")
    private User scannedByUser;

    @Column(name = "voided_at")
    private Instant voidedAt;

    protected Ticket() {
    }

    public Ticket(
            Booking booking,
            String ticketCode,
            String qrNonce,
            Integer keyVersion,
            String qrTokenHash,
            TicketDeliveryMode deliveryMode,
            TicketStatus status,
            Instant issuedAt
    ) {
        this.booking = booking;
        this.ticketCode = ticketCode;
        this.qrNonce = qrNonce;
        this.keyVersion = keyVersion;
        this.qrTokenHash = qrTokenHash;
        this.deliveryMode = deliveryMode;
        this.status = status;
        this.issuedAt = issuedAt;
    }

    public Long getId() {
        return id;
    }

    public Booking getBooking() {
        return booking;
    }

    public String getTicketCode() {
        return ticketCode;
    }

    public String getQrNonce() {
        return qrNonce;
    }

    public Integer getKeyVersion() {
        return keyVersion;
    }

    public String getQrTokenHash() {
        return qrTokenHash;
    }

    public TicketDeliveryMode getDeliveryMode() {
        return deliveryMode;
    }

    public TicketStatus getStatus() {
        return status;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getScannedAt() {
        return scannedAt;
    }

    public User getScannedByUser() {
        return scannedByUser;
    }

    public Instant getVoidedAt() {
        return voidedAt;
    }

    public void markVoided(Instant voidedAt) {
        this.status = TicketStatus.VOIDED;
        this.voidedAt = voidedAt;
    }

    public void markUsed(User scannedByUser, Instant scannedAt) {
        this.status = TicketStatus.USED;
        this.scannedByUser = scannedByUser;
        this.scannedAt = scannedAt;
    }
}
