package com.cinepulse.food;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class FoodDtos {

    private FoodDtos() {
    }

    public record FoodCategoryDto(
            Long id,
            String name,
            int displayOrder,
            boolean active
    ) {
    }

    public record FoodItemDto(
            Long id,
            Long categoryId,
            String categoryName,
            String name,
            String description,
            String portionLabel,
            BigDecimal price,
            String imageUrl,
            boolean veg,
            boolean available,
            boolean active,
            int maxQtyPerOrder
    ) {
    }

    public record FoodComboDto(
            Long id,
            Long categoryId,
            String categoryName,
            String name,
            String description,
            BigDecimal price,
            String imageUrl,
            boolean veg,
            boolean available,
            boolean active,
            int maxQtyPerOrder,
            List<String> includedItems
    ) {
    }

    public record FoodMenuResponse(
            List<FoodCategoryDto> categories,
            List<FoodItemDto> items,
            List<FoodComboDto> combos
    ) {
    }

    public record FoodOrderSelectionItem(
            Long foodItemId,
            Long foodComboId,
            @Min(1) @Max(10) int quantity
    ) {
    }

    public record UpsertBookingFoodOrderRequest(
            @Pattern(regexp = "PICKUP|INTERVAL_SEAT_DELIVERY", message = "orderType must be PICKUP or INTERVAL_SEAT_DELIVERY")
            String orderType,
            Long deliverySeatId,
            @NotNull List<@Valid FoodOrderSelectionItem> items
    ) {
    }

    public record BookingFoodOrderItemDto(
            Long id,
            Long foodItemId,
            Long foodComboId,
            String itemName,
            BigDecimal unitPrice,
            int quantity,
            BigDecimal lineTotal
    ) {
    }

    public record FoodOrderStatusHistoryDto(
            String oldStatus,
            String newStatus,
            String note,
            Instant changedAt
    ) {
    }

    public record BookingFoodOrderDto(
            Long id,
            Long bookingId,
            String bookingReference,
            String movieTitle,
            String theaterName,
            String screenName,
            Instant showStartAt,
            String orderType,
            Long deliverySeatId,
            String deliverySeatLabel,
            BigDecimal foodSubtotal,
            BigDecimal deliveryFee,
            BigDecimal foodTotal,
            String status,
            Instant scheduledDeliveryAt,
            Instant cutoffAt,
            BigDecimal refundedAmount,
            List<BookingFoodOrderItemDto> items,
            List<FoodOrderStatusHistoryDto> history
    ) {
    }

    public record AdvanceFoodOrderStatusRequest(
            @NotBlank String newStatus,
            String note
    ) {
    }

    public record UpsertFoodItemRequest(
            @NotNull Long categoryId,
            @NotBlank String name,
            String description,
            String portionLabel,
            @NotNull @DecimalMin("0.00") BigDecimal price,
            String imageUrl,
            boolean veg,
            boolean available,
            boolean active,
            @Min(1) @Max(20) int maxQtyPerOrder
    ) {
    }
}
