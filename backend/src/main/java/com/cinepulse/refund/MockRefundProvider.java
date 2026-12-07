package com.cinepulse.refund;

import com.cinepulse.common.BadRequestException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;

/**
 * Single {@link RefundProvider} implementation performing offline {@code MOCK} refunds with
 * zero network calls and zero production failure toggles.
 */
@Service
public class MockRefundProvider implements RefundProvider {

    @Override
    public RefundExecutionResult process(BigDecimal amount, String refundRef) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("INVALID_REFUND_AMOUNT", "Refund amount must be positive");
        }
        if (!StringUtils.hasText(refundRef)) {
            throw new BadRequestException("INVALID_REFUND_REF", "refundRef is required");
        }
        return new RefundExecutionResult(RefundStatus.PROCESSED, "Simulated MOCK refund processed");
    }
}
