package com.cinepulse.pricing;

import com.cinepulse.common.BadRequestException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure, stateless monetary pricing calculations using exact {@link BigDecimal} scale-2
 * {@link RoundingMode#HALF_UP} arithmetic matching PostgreSQL {@code NUMERIC(10,2)} rules.
 */
@Service
public class PricingService {

    /**
     * Computes a frozen {@code show_seats.price} snapshot from a show's base price and
     * seat-category multiplier: {@code ROUND(basePrice * categoryMultiplier, 2, HALF_UP)}.
     */
    public BigDecimal calculateSeatPrice(BigDecimal basePrice, BigDecimal categoryMultiplier) {
        if (basePrice == null || basePrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("INVALID_BASE_PRICE", "basePrice must be greater than zero");
        }
        if (basePrice.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("INVALID_BASE_PRICE", "basePrice supports at most 2 decimal places");
        }
        if (categoryMultiplier == null || categoryMultiplier.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("INVALID_MULTIPLIER", "Seat category multiplier must be positive");
        }
        if (categoryMultiplier.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("INVALID_MULTIPLIER", "Seat category multiplier supports at most 2 decimal places");
        }
        return basePrice.multiply(categoryMultiplier).setScale(2, RoundingMode.HALF_UP);
    }
}
