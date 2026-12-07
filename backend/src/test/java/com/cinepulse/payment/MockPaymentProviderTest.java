package com.cinepulse.payment;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.payment.PaymentDtos.SimulatedPaymentOutcome;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockPaymentProviderTest {

    private final MockPaymentProvider provider = new MockPaymentProvider();

    @Test
    void settleReturnsMockModeGatewayAndUniqueSimTxnReferences() {
        Set<String> refs = new HashSet<>();
        for (SimulatedPaymentOutcome outcome : SimulatedPaymentOutcome.values()) {
            PaymentProvider.PaymentSettlementResult res = provider.settle(outcome, new BigDecimal("0.00"));
            assertThat(res.outcome()).isEqualTo(outcome);
            assertThat(res.paymentMode()).isEqualTo(PaymentMode.MOCK);
            assertThat(res.providerCode()).isEqualTo(PaymentProviderCode.MOCK_GATEWAY);
            assertThat(res.transactionRef()).matches("^SIM-TXN-[0-9A-HJKMNP-TV-Z]{12}$");
            refs.add(res.transactionRef());
        }
        assertThat(refs).hasSize(SimulatedPaymentOutcome.values().length);
    }

    @Test
    void settleRejectsNullOutcomeOrNegativeAmount() {
        assertThatThrownBy(() -> provider.settle(null, BigDecimal.TEN))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_SIMULATE_OUTCOME");

        assertThatThrownBy(() -> provider.settle(SimulatedPaymentOutcome.SUCCESS, new BigDecimal("-0.01")))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_PAYMENT_AMOUNT");
    }
}
