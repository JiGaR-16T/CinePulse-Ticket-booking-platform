package com.cinepulse.payment.stripe;

import com.cinepulse.common.StripePaymentEvents.CancelPendingStripeIntentsEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Best-effort post-commit hook cancelling pending Stripe PaymentIntents when a seat hold is
 * cancelled by the user or swept on expiry.
 */
@Component
@Profile("!foundation-smoke")
public class StripePaymentIntentCanceller {

    private final StripeGatewayClient stripeGatewayClient;

    public StripePaymentIntentCanceller(StripeGatewayClient stripeGatewayClient) {
        this.stripeGatewayClient = stripeGatewayClient;
    }

    @EventListener
    public void onCancelPendingIntents(CancelPendingStripeIntentsEvent event) {
        if (event != null) {
            cancelAllQuietly(event.paymentIntentIds());
        }
    }

    public void cancelQuietly(String paymentIntentId) {
        stripeGatewayClient.cancelPaymentIntentQuietly(paymentIntentId);
    }

    public void cancelAllQuietly(List<String> paymentIntentIds) {
        if (paymentIntentIds == null) {
            return;
        }
        for (String id : paymentIntentIds) {
            stripeGatewayClient.cancelPaymentIntentQuietly(id);
        }
    }
}
