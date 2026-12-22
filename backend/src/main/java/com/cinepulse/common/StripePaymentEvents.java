package com.cinepulse.common;

import java.util.List;

/**
 * Decoupled Spring application events keeping top-level modules ({@code booking}, {@code payment},
 * {@code refund}) strictly acyclic.
 */
public final class StripePaymentEvents {

    private StripePaymentEvents() {
    }

    public record CancelPendingStripeIntentsEvent(List<String> paymentIntentIds) {
    }

    public record LateStripePaymentRefundEvent(long paymentId, String reason) {
    }
}
