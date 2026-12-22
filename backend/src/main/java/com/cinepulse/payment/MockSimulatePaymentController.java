package com.cinepulse.payment;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.payment.PaymentDtos.SimulatePaymentRequest;
import com.cinepulse.payment.PaymentDtos.SimulatePaymentResponse;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Automated-test-only simulated payment endpoint ({@code POST /api/v1/payments/simulate}).
 * Strictly unreachable when {@code PAYMENT_MODE=STRIPE}.
 */
@RestController
@RequestMapping("/api/v1/payments")
@Profile("!foundation-smoke")
@ConditionalOnProperty(
        prefix = "cinepulse.payment",
        name = "mode",
        havingValue = "MOCK",
        matchIfMissing = true
)
public class MockSimulatePaymentController {

    private final PaymentService paymentService;

    public MockSimulatePaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/simulate")
    public ResponseEntity<SimulatePaymentResponse> simulatePayment(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SimulatePaymentRequest request
    ) {
        return ResponseEntity.ok(paymentService.simulate(principal.uid(), idempotencyKey, request));
    }
}
