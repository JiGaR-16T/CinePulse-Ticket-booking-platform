package com.cinepulse.food;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "booking_food_orders")
public class BookingFoodOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false, unique = true)
    private Long bookingId;

    @Column(name = "order_type", nullable = false, length = 32)
    private String orderType = "PICKUP";

    @Column(name = "delivery_seat_id")
    private Long deliverySeatId;

    @Column(name = "delivery_seat_label", length = 32)
    private String deliverySeatLabel;

    @Column(name = "food_subtotal", nullable = false, precision = 10, scale = 2)
    private BigDecimal foodSubtotal = BigDecimal.ZERO;

    @Column(name = "delivery_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal deliveryFee = BigDecimal.ZERO;

    @Column(name = "food_total", nullable = false, precision = 10, scale = 2)
    private BigDecimal foodTotal = BigDecimal.ZERO;

    @Column(name = "status", nullable = false, length = 32)
    private String status = "PENDING_PAYMENT";

    @Column(name = "scheduled_delivery_at")
    private Instant scheduledDeliveryAt;

    @Column(name = "refunded_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal refundedAmount = BigDecimal.ZERO;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BookingFoodOrder() {
    }

    public Long getId() { return id; }
    public Long getBookingId() { return bookingId; }
    public String getOrderType() { return orderType; }
    public Long getDeliverySeatId() { return deliverySeatId; }
    public String getDeliverySeatLabel() { return deliverySeatLabel; }
    public BigDecimal getFoodSubtotal() { return foodSubtotal; }
    public BigDecimal getDeliveryFee() { return deliveryFee; }
    public BigDecimal getFoodTotal() { return foodTotal; }
    public String getStatus() { return status; }
    public Instant getScheduledDeliveryAt() { return scheduledDeliveryAt; }
    public BigDecimal getRefundedAmount() { return refundedAmount; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
