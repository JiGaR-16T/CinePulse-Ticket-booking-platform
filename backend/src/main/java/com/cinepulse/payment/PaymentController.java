package com.cinepulse.payment;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.payment.PaymentDtos.PaymentStatusDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated payment status lookup endpoint ({@code GET /api/v1/payments/{id}}).
 * Simulated {@code POST /api/v1/payments/simulate} lives in {@link MockSimulatePaymentController}
 * and is disabled whenever {@code PAYMENT_MODE=STRIPE}.
 */
@RestController
@RequestMapping("/api/v1/payments")
@Profile("!foundation-smoke")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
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
