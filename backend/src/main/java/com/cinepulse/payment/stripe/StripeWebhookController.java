package com.cinepulse.payment.stripe;

import com.cinepulse.config.WebhookRawBodyFilter;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripeWebhookAckResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Signature-verified Stripe webhook receiver ({@code POST /api/v1/webhooks/stripe}).
 * Raw request bytes are preserved by {@link WebhookRawBodyFilter}.
 */
@RestController
@RequestMapping("/api/v1/webhooks/stripe")
@Profile("!foundation-smoke")
public class StripeWebhookController {

    private final StripePaymentService stripePaymentService;

    public StripeWebhookController(StripePaymentService stripePaymentService) {
        this.stripePaymentService = stripePaymentService;
    }

    @PostMapping
    public ResponseEntity<StripeWebhookAckResponse> receiveWebhook(
            @RequestHeader(name = "Stripe-Signature", required = false) String stripeSignature,
            HttpServletRequest request
    ) throws IOException {
        byte[] rawBody = WebhookRawBodyFilter.getRawBody(request);
        if (rawBody == null) {
            rawBody = request.getInputStream().readAllBytes();
        }
        return ResponseEntity.ok(stripePaymentService.handleWebhook(rawBody, stripeSignature));
    }
}
