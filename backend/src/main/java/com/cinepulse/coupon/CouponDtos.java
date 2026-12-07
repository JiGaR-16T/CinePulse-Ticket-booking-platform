package com.cinepulse.coupon;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;

/**
 * Immutable DTO contracts for public offers, checkout coupon preview validation,
 * and admin coupon management.
 */
public final class CouponDtos {

    private CouponDtos() {
    }

    public record CouponPublicDto(
            Long id,
            String code,
            String description,
            DiscountType discountType,
            BigDecimal discountValue,
            BigDecimal maxDiscount,
            String discountDescription,
            BigDecimal minOrderAmount,
            Instant validFrom,
            Instant validUntil
    ) {
    }

    public record CouponValidateRequest(
            @NotNull(message = "bookingId is required")
            @Positive(message = "bookingId must be positive")
            Long bookingId,

            @NotBlank(message = "Coupon code is required")
            @Size(max = 32, message = "Coupon code must not exceed 32 characters")
            String code
    ) {
        public CouponValidateRequest {
            code = code == null ? null : code.trim();
        }
    }

    public record CouponValidateResponse(
            boolean valid,
            String code,
            BigDecimal discountAmount,
            BigDecimal finalTotal,
            String message
    ) {
    }

    public record AdminCouponDto(
            Long id,
            String code,
            String description,
            DiscountType discountType,
            BigDecimal discountValue,
            BigDecimal maxDiscount,
            BigDecimal minOrderAmount,
            Instant validFrom,
            Instant validUntil,
            Integer usageLimit,
            Integer usedCount,
            Integer maxUsesPerUser,
            @JsonProperty("isActive") boolean isActive
    ) {
    }

    public record AdminCouponRequest(
            @NotBlank(message = "Coupon code is required")
            @Size(min = 2, max = 32, message = "Coupon code must be between 2 and 32 characters")
            @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Coupon code may only contain letters, digits, underscores, or hyphens")
            String code,

            @NotBlank(message = "Description is required")
            @Size(max = 255, message = "Description must not exceed 255 characters")
            String description,

            @NotNull(message = "discountType is required")
            DiscountType discountType,

            @NotNull(message = "discountValue is required")
            @DecimalMin(value = "0.01", message = "discountValue must be greater than zero")
            @Digits(integer = 8, fraction = 2, message = "discountValue supports at most 8 integer digits and 2 decimal places")
            BigDecimal discountValue,

            @DecimalMin(value = "0.00", message = "maxDiscount must be non-negative")
            @Digits(integer = 8, fraction = 2, message = "maxDiscount supports at most 8 integer digits and 2 decimal places")
            BigDecimal maxDiscount,

            @NotNull(message = "minOrderAmount is required")
            @DecimalMin(value = "0.00", message = "minOrderAmount must be non-negative")
            @Digits(integer = 8, fraction = 2, message = "minOrderAmount supports at most 8 integer digits and 2 decimal places")
            BigDecimal minOrderAmount,

            @NotNull(message = "validFrom is required")
            Instant validFrom,

            @NotNull(message = "validUntil is required")
            Instant validUntil,

            @NotNull(message = "usageLimit is required")
            @Min(value = 1, message = "usageLimit must be at least 1")
            Integer usageLimit,

            @NotNull(message = "maxUsesPerUser is required")
            @Min(value = 1, message = "maxUsesPerUser must be at least 1")
            Integer maxUsesPerUser,

            @NotNull(message = "isActive is required")
            @JsonProperty("isActive")
            Boolean isActive
    ) {
        public AdminCouponRequest {
            code = code == null ? null : code.trim().toUpperCase(Locale.ROOT);
            description = description == null ? null : description.trim();
        }
    }
}
