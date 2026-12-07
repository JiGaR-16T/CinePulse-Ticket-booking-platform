package com.cinepulse.payment;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.payment.PaymentDtos.PaymentStatusDto;
import com.cinepulse.payment.PaymentDtos.SimulatePaymentRequest;
import com.cinepulse.payment.PaymentDtos.SimulatePaymentResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated simulated payment endpoints ({@code POST /api/v1/payments/simulate},
 * {@code GET /api/v1/payments/{id}}).
 */
@RestController
@RequestMapping("/api/v1/payments")
@Profile("!foundation-smoke")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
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

    @GetMapping("/{id}")
    public ResponseEntity<PaymentStatusDto> getPaymentStatus(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long paymentId
    ) {
        boolean isAdmin = "ADMIN".equals(principal.role());
        return ResponseEntity.ok(paymentService.getPaymentStatus(principal.uid(), isAdmin, paymentId));
    }
}
