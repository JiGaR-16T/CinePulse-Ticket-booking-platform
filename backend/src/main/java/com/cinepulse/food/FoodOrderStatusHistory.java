package com.cinepulse.food;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "food_order_status_history")
public class FoodOrderStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "food_order_id", nullable = false)
    private Long foodOrderId;

    @Column(name = "old_status", length = 32)
    private String oldStatus;

    @Column(name = "new_status", nullable = false, length = 32)
    private String newStatus;

    @Column(name = "updated_by_user_id")
    private Long updatedByUserId;

    @Column(name = "note", columnDefinition = "text")
    private String note;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    protected FoodOrderStatusHistory() {
    }

    public Long getId() { return id; }
    public Long getFoodOrderId() { return foodOrderId; }
    public String getOldStatus() { return oldStatus; }
    public String getNewStatus() { return newStatus; }
    public Long getUpdatedByUserId() { return updatedByUserId; }
    public String getNote() { return note; }
    public Instant getChangedAt() { return changedAt; }
}
