package com.cinepulse.food;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "food_combo_items")
public class FoodComboItem {

    @EmbeddedId
    private FoodComboItemId id;

    @Column(name = "quantity", nullable = false)
    private int quantity = 1;

    protected FoodComboItem() {
    }

    public FoodComboItemId getId() { return id; }
    public int getQuantity() { return quantity; }
}
