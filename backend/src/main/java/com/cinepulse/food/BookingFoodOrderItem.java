package com.cinepulse.food;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "booking_food_order_items")
public class BookingFoodOrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "food_order_id", nullable = false)
    private Long foodOrderId;

    @Column(name = "food_item_id")
    private Long foodItemId;

    @Column(name = "food_combo_id")
    private Long foodComboId;

    @Column(name = "item_name_snapshot", nullable = false, length = 120)
    private String itemNameSnapshot;

    @Column(name = "unit_price_snapshot", nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPriceSnapshot;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "line_total", nullable = false, precision = 10, scale = 2)
    private BigDecimal lineTotal;

    protected BookingFoodOrderItem() {
    }

    public Long getId() { return id; }
    public Long getFoodOrderId() { return foodOrderId; }
    public Long getFoodItemId() { return foodItemId; }
    public Long getFoodComboId() { return foodComboId; }
    public String getItemNameSnapshot() { return itemNameSnapshot; }
    public BigDecimal getUnitPriceSnapshot() { return unitPriceSnapshot; }
    public int getQuantity() { return quantity; }
    public BigDecimal getLineTotal() { return lineTotal; }
}
