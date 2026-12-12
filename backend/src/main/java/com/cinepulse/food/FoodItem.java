package com.cinepulse.food;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "food_items")
public class FoodItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private FoodCategory category;

    @Column(name = "name", nullable = false, unique = true, length = 120)
    private String name;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "portion_label", length = 80)
    private String portionLabel;

    @Column(name = "price", nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Column(name = "image_url", columnDefinition = "text")
    private String imageUrl;

    @Column(name = "is_veg", nullable = false)
    private boolean veg = true;

    @Column(name = "is_available", nullable = false)
    private boolean available = true;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "max_qty_per_order", nullable = false)
    private int maxQtyPerOrder = 10;

    protected FoodItem() {
    }

    public Long getId() { return id; }
    public FoodCategory getCategory() { return category; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getPortionLabel() { return portionLabel; }
    public BigDecimal getPrice() { return price; }
    public String getImageUrl() { return imageUrl; }
    public boolean isVeg() { return veg; }
    public boolean isAvailable() { return available; }
    public boolean isActive() { return active; }
    public int getMaxQtyPerOrder() { return maxQtyPerOrder; }
}
