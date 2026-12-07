package com.cinepulse.payment;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.payment.PaymentDtos.SimulatedPaymentOutcome;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;

/**
 * Single {@link PaymentProvider} implementation executing offline demo settlements without
 * external network calls, payment SDKs, or real card/UPI data.
 */
@Service
public class MockPaymentProvider implements PaymentProvider {

    private static final char[] CROCKFORD_BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int REF_RANDOM_LEN = 12;
    private static final String REF_PREFIX = "SIM-TXN-";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Override
    public PaymentSettlementResult settle(SimulatedPaymentOutcome simulatedOutcome, BigDecimal amount) {
        if (simulatedOutcome == null) {
            throw new BadRequestException("INVALID_SIMULATE_OUTCOME", "simulateOutcome is required");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_PAYMENT_AMOUNT", "Payment amount must be non-negative");
        }
        return new PaymentSettlementResult(
                simulatedOutcome,
                PaymentMode.MOCK,
                PaymentProviderCode.MOCK_GATEWAY,
                REF_PREFIX + randomCrockfordBase32(REF_RANDOM_LEN)
        );
    }

    private static String randomCrockfordBase32(int length) {
        char[] out = new char[length];
        for (int i = 0; i < length; i++) {
            out[i] = CROCKFORD_BASE32[SECURE_RANDOM.nextInt(CROCKFORD_BASE32.length)];
        }
        return new String(out);
    }
}
