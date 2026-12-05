package com.cinepulse.pricing;

import com.cinepulse.common.BadRequestException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;

/**
 * Pure, stateless monetary pricing calculations using exact {@link BigDecimal} scale-2
 * {@link RoundingMode#HALF_UP} arithmetic matching PostgreSQL {@code NUMERIC(10,2)} rules.
 */
@Service
public class PricingService {

    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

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

    /**
     * Sums frozen seat prices for a hold or booking into {@code ticket_subtotal}.
     */
    public BigDecimal calculateSubtotal(Collection<BigDecimal> seatPrices) {
        if (seatPrices == null || seatPrices.isEmpty()) {
            throw new BadRequestException("INVALID_SEAT_PRICES", "At least one seat price is required");
        }
        BigDecimal sum = ZERO_MONEY;
        for (BigDecimal price : seatPrices) {
            if (price == null || price.compareTo(BigDecimal.ZERO) < 0) {
                throw new BadRequestException("INVALID_SEAT_PRICES", "Seat prices must be non-null and non-negative");
            }
            if (price.stripTrailingZeros().scale() > 2) {
                throw new BadRequestException("INVALID_SEAT_PRICES", "Seat prices support at most 2 decimal places");
            }
            sum = sum.add(price);
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Computes per-booking convenience fee: {@code MIN(ROUND(subtotal * rate, 2, HALF_UP), maxInr)},
     * matching PostgreSQL {@code chk_bk_total_math}.
     */
    public BigDecimal calculateConvenienceFee(BigDecimal subtotal, BigDecimal rate, BigDecimal maxInr) {
        if (subtotal == null || subtotal.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_SUBTOTAL", "subtotal must be non-negative");
        }
        if (rate == null || rate.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_FEE_RATE", "convenience fee rate must be non-negative");
        }
        if (maxInr == null || maxInr.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_FEE_CAP", "convenience fee cap must be non-negative");
        }
        BigDecimal rounded = subtotal.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        return rounded.min(maxInr).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Computes {@code total_price = MAX(0.00, subtotal + convenienceFee - discountAmount)}
     * matching PostgreSQL {@code chk_bk_total_math}.
     */
    public BigDecimal calculateTotalPrice(BigDecimal subtotal, BigDecimal convenienceFee, BigDecimal discountAmount) {
        if (subtotal == null || subtotal.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_SUBTOTAL", "subtotal must be non-negative");
        }
        if (convenienceFee == null || convenienceFee.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_CONVENIENCE_FEE", "convenienceFee must be non-negative");
        }
        BigDecimal effectiveDiscount = discountAmount == null ? ZERO_MONEY : discountAmount;
        if (effectiveDiscount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_DISCOUNT", "discountAmount must be non-negative");
        }
        BigDecimal total = subtotal.add(convenienceFee).subtract(effectiveDiscount);
        if (total.compareTo(BigDecimal.ZERO) < 0) {
            return ZERO_MONEY;
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }
}
