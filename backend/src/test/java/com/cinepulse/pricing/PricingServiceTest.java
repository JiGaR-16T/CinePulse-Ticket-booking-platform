package com.cinepulse.pricing;

import com.cinepulse.common.BadRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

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
    void calculatesSubtotalConvenienceFeeWithCapAndTotalPriceUsingHalfUp() {
        BigDecimal subtotal = pricingService.calculateSubtotal(List.of(
                new BigDecimal("200.00"),
                new BigDecimal("249.99")
        ));
        assertThat(subtotal).isEqualByComparingTo("449.99");
        assertThat(pricingService.calculateConvenienceFee(subtotal, new BigDecimal("0.10"), new BigDecimal("150.00")))
                .isEqualByComparingTo("45.00");

        // HALF_UP boundaries: 12.50 * 0.10 = 1.25; 12.55 * 0.10 = 1.255 -> 1.26
        assertThat(pricingService.calculateConvenienceFee(
                new BigDecimal("12.50"), new BigDecimal("0.10"), new BigDecimal("150.00")))
                .isEqualByComparingTo("1.25");
        assertThat(pricingService.calculateConvenienceFee(
                new BigDecimal("12.55"), new BigDecimal("0.10"), new BigDecimal("150.00")))
                .isEqualByComparingTo("1.26");

        // ₹150.00 cap check (10% of 2000.00 = 200.00 -> capped at 150.00)
        BigDecimal highSubtotal = pricingService.calculateSubtotal(Collections.nCopies(10, new BigDecimal("200.00")));
        assertThat(highSubtotal).isEqualByComparingTo("2000.00");
        BigDecimal cappedFee = pricingService.calculateConvenienceFee(
                highSubtotal, new BigDecimal("0.10"), new BigDecimal("150.00"));
        assertThat(cappedFee).isEqualByComparingTo("150.00");
        assertThat(pricingService.calculateTotalPrice(highSubtotal, cappedFee, BigDecimal.ZERO))
                .isEqualByComparingTo("2150.00");

        // Zero subtotal / zero floor on large discount
        assertThat(pricingService.calculateSubtotal(List.of(BigDecimal.ZERO)))
                .isEqualByComparingTo("0.00");
        assertThat(pricingService.calculateConvenienceFee(
                BigDecimal.ZERO, new BigDecimal("0.10"), new BigDecimal("150.00")))
                .isEqualByComparingTo("0.00");
        assertThat(pricingService.calculateTotalPrice(
                new BigDecimal("100.00"), new BigDecimal("10.00"), new BigDecimal("500.00")))
                .isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsInvalidBookingPricingInputs() {
        assertThatThrownBy(() -> pricingService.calculateSubtotal(null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSubtotal(List.of()))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSubtotal(Collections.singletonList(null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSubtotal(List.of(new BigDecimal("-1.00"))))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateSubtotal(List.of(new BigDecimal("10.123"))))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> pricingService.calculateConvenienceFee(
                new BigDecimal("-1.00"), new BigDecimal("0.10"), new BigDecimal("150.00")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateConvenienceFee(
                BigDecimal.TEN, new BigDecimal("-0.01"), new BigDecimal("150.00")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateConvenienceFee(
                BigDecimal.TEN, new BigDecimal("0.10"), new BigDecimal("-1.00")))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> pricingService.calculateTotalPrice(
                new BigDecimal("-1.00"), BigDecimal.ZERO, BigDecimal.ZERO))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateTotalPrice(
                BigDecimal.TEN, new BigDecimal("-1.00"), BigDecimal.ZERO))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> pricingService.calculateTotalPrice(
                BigDecimal.TEN, BigDecimal.ONE, new BigDecimal("-1.00")))
                .isInstanceOf(BadRequestException.class);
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
