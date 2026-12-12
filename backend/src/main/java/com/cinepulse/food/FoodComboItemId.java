package com.cinepulse.food;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class FoodComboItemId implements Serializable {

    @Column(name = "combo_id", nullable = false)
    private Long comboId;

    @Column(name = "food_item_id", nullable = false)
    private Long foodItemId;

    protected FoodComboItemId() {
    }

    public FoodComboItemId(Long comboId, Long foodItemId) {
        this.comboId = comboId;
        this.foodItemId = foodItemId;
    }

    public Long getComboId() { return comboId; }
    public Long getFoodItemId() { return foodItemId; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FoodComboItemId that)) return false;
        return Objects.equals(comboId, that.comboId) && Objects.equals(foodItemId, that.foodItemId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(comboId, foodItemId);
    }
}
