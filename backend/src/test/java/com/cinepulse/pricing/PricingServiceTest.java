package com.cinepulse.pricing;

import com.cinepulse.common.BadRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PricingServiceTest {

    private final PricingService pricingService = new PricingService();

    @Test
    void calculatesFrozenSeatPricesUsingExactHalfUpScale2Arithmetic() {
        assertThat(pricingService.calculateSeatPrice(new BigDecimal("200.00"), new BigDecimal("1.00")))
                .isEqualByComparingTo("200.00");
        assertThat(pricingService.calculateSeatPrice(new BigDecimal("200.00"), new BigDecimal("1.25")))
                .isEqualByComparingTo("250.00");
        assertThat(pricingService.calculateSeatPrice(new BigDecimal("200.00"), new BigDecimal("2.35")))
                .isEqualByComparingTo("470.00");

        // Decimal rounding (HALF_UP) cases
        assertThat(pricingService.calculateSeatPrice(new BigDecimal("199.99"), new BigDecimal("1.25")))
                .isEqualByComparingTo("249.99"); // 249.9875 -> 249.99
        assertThat(pricingService.calculateSeatPrice(new BigDecimal("100.02"), new BigDecimal("1.25")))
                .isEqualByComparingTo("125.03"); // 125.0250 -> 125.03 (HALF_UP)
        assertThat(pricingService.calculateSeatPrice(new BigDecimal("100.01"), new BigDecimal("1.15")))
                .isEqualByComparingTo("115.01"); // 115.0115 -> 115.01
    }

    @Test
    void rejectsInvalidBasePricesAndMultipliers() {
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(null, new BigDecimal("1.00")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(new BigDecimal("0.00"), new BigDecimal("1.00")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(new BigDecimal("-50.00"), new BigDecimal("1.00")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(new BigDecimal("100.123"), new BigDecimal("1.00")))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> pricingService.calculateSeatPrice(new BigDecimal("100.00"), null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(new BigDecimal("100.00"), BigDecimal.ZERO))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(new BigDecimal("100.00"), new BigDecimal("-1.50")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(new BigDecimal("100.00"), new BigDecimal("1.255")))
                .isInstanceOf(BadRequestException.class);
    }
}
