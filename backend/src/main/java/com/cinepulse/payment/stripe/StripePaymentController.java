package com.cinepulse.payment.stripe;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeCheckoutSessionRequest;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeCheckoutSessionResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeIntentRequest;
import com.cinepulse.payment.stripe.StripePaymentDtos.CreateStripeIntentResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripeConfigResponse;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripePaymentStatusResponse;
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
 * Authenticated Stripe test-mode PaymentIntent endpoints ({@code GET /config},
 * {@code POST /create-intent}, {@code GET /{paymentId}}).
 */
@RestController
@RequestMapping("/api/v1/payments/stripe")
@Profile("!foundation-smoke")
public class StripePaymentController {

    private final StripePaymentService stripePaymentService;

    public StripePaymentController(StripePaymentService stripePaymentService) {
        this.stripePaymentService = stripePaymentService;
    }

    @GetMapping("/config")
    public ResponseEntity<StripeConfigResponse> getConfig() {
        return ResponseEntity.ok(stripePaymentService.getClientConfig());
    }

    @PostMapping("/create-intent")
    public ResponseEntity<CreateStripeIntentResponse> createIntent(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateStripeIntentRequest request
    ) {
        return ResponseEntity.ok(
                stripePaymentService.createIntent(principal.uid(), idempotencyKey, request)
        );
    }

    @PostMapping("/create-checkout-session")
    public ResponseEntity<CreateStripeCheckoutSessionResponse> createCheckoutSession(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateStripeCheckoutSessionRequest request
    ) {
        return ResponseEntity.ok(
                stripePaymentService.createCheckoutSession(principal.uid(), idempotencyKey, request)
        );
    }

    @GetMapping("/{paymentId}")
    public ResponseEntity<StripePaymentStatusResponse> getPaymentStatus(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("paymentId") long paymentId
    ) {
        boolean isAdmin = "ADMIN".equals(principal.role());
        return ResponseEntity.ok(
                stripePaymentService.getStripePaymentStatus(principal.uid(), isAdmin, paymentId)
        );
    }
}
