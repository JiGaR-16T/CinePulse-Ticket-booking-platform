package com.cinepulse.payment.stripe;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.StripeRefundPort;
import com.cinepulse.config.AppProperties;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Refund;
import com.stripe.model.StripeObject;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.RefundCreateParams;
import com.stripe.param.checkout.SessionCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Official {@code stripe-java} implementation restricted strictly to test-mode keys
 * ({@code sk_test_}/{@code pk_test_}). Never accepts or stores card numbers, CVVs, or PANs.
 */
@Service
@Profile("!foundation-smoke")
public class SdkStripeGatewayClient implements StripeGatewayClient, StripeRefundPort {

    private static final Logger log = LoggerFactory.getLogger(SdkStripeGatewayClient.class);

    private final AppProperties appProperties;

    public SdkStripeGatewayClient(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    @Override
    public StripeIntentSnapshot createPaymentIntent(CreateIntentCommand command) {
        String apiKey = requireTestSecretKey();
        PaymentIntentCreateParams.Builder builder = PaymentIntentCreateParams.builder()
                .setAmount(command.amountPaise())
                .setCurrency(command.currency().toLowerCase())
                .setAutomaticPaymentMethods(
                        PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
                                .setEnabled(true)
                                .build()
                );
        if (StringUtils.hasText(command.description())) {
            builder.setDescription(command.description());
        }
        if (command.metadata() != null) {
            for (Map.Entry<String, String> entry : command.metadata().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    builder.putMetadata(entry.getKey(), entry.getValue());
                }
            }
        }

        RequestOptions options = RequestOptions.builder()
                .setApiKey(apiKey)
                .setIdempotencyKey(command.idempotencyKey())
                .setConnectTimeout(5000)
                .setReadTimeout(15000)
                .build();

        try {
            PaymentIntent pi = PaymentIntent.create(builder.build(), options);
            return toSnapshot(pi);
        } catch (StripeException ex) {
            log.warn("Stripe PaymentIntent creation failed code={} status={}", ex.getCode(), ex.getStatusCode());
            throw new BadRequestException(
                    "STRIPE_CREATE_INTENT_FAILED",
                    ex.getUserMessage() != null ? ex.getUserMessage() : "Unable to initialize Stripe payment"
            );
        }
    }

    @Override
    public StripeIntentSnapshot retrievePaymentIntent(String paymentIntentId) {
        String apiKey = requireTestSecretKey();
        RequestOptions options = RequestOptions.builder()
                .setApiKey(apiKey)
                .setConnectTimeout(5000)
                .setReadTimeout(15000)
                .build();
        try {
            PaymentIntent pi = PaymentIntent.retrieve(paymentIntentId, options);
            return toSnapshot(pi);
        } catch (StripeException ex) {
            log.warn("Stripe PaymentIntent retrieve failed id={} code={}", paymentIntentId, ex.getCode());
            throw new BadRequestException(
                    "STRIPE_RETRIEVE_FAILED",
                    "Unable to verify payment status with Stripe"
            );
        }
    }

    @Override
    public void cancelPaymentIntentQuietly(String paymentIntentId) {
        if (!StringUtils.hasText(paymentIntentId)) {
            return;
        }
        AppProperties.Stripe stripe = appProperties.payment().stripe();
        if (stripe == null || !StringUtils.hasText(stripe.secretKey())) {
            return;
        }
        if (stripe.secretKey().trim().startsWith("sk_live_")) {
            return;
        }
        RequestOptions options = RequestOptions.builder()
                .setApiKey(stripe.secretKey().trim())
                .setConnectTimeout(5000)
                .setReadTimeout(10000)
                .build();
        try {
            PaymentIntent pi = PaymentIntent.retrieve(paymentIntentId, options);
            String st = pi.getStatus();
            if ("requires_payment_method".equals(st)
                    || "requires_capture".equals(st)
                    || "requires_confirmation".equals(st)
                    || "requires_action".equals(st)) {
                pi.cancel(options);
                log.info("Cancelled Stripe PaymentIntent id={} after hold release/expiry", paymentIntentId);
            }
        } catch (StripeException ex) {
            log.warn("Best-effort cancel failed for Stripe PaymentIntent id={} code={}", paymentIntentId, ex.getCode());
        }
    }

    @Override
    public StripeCheckoutSessionSnapshot createCheckoutSession(CreateCheckoutSessionCommand command) {
        String apiKey = requireTestSecretKey();
        SessionCreateParams.LineItem.PriceData.ProductData productData =
                SessionCreateParams.LineItem.PriceData.ProductData.builder()
                        .setName(command.productName())
                        .setDescription(StringUtils.hasText(command.productDescription())
                                ? command.productDescription()
                                : "CinePulse Movie Ticket Booking")
                        .build();

        SessionCreateParams.LineItem lineItem = SessionCreateParams.LineItem.builder()
                .setQuantity(1L)
                .setPriceData(SessionCreateParams.LineItem.PriceData.builder()
                        .setCurrency(command.currency().toLowerCase())
                        .setUnitAmount(command.amountPaise())
                        .setProductData(productData)
                        .build())
                .build();

        SessionCreateParams.PaymentIntentData.Builder piData = SessionCreateParams.PaymentIntentData.builder();
        SessionCreateParams.Builder builder = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setSuccessUrl(command.successUrl())
                .setCancelUrl(command.cancelUrl())
                // Required for Stripe India accounts exporting/settling INR card transactions.
                .setBillingAddressCollection(SessionCreateParams.BillingAddressCollection.REQUIRED)
                .setExpiresAt(command.expiresAtEpochSeconds())
                .addLineItem(lineItem);

        if (StringUtils.hasText(command.customerEmail())) {
            builder.setCustomerEmail(command.customerEmail().trim());
        }
        if (command.metadata() != null) {
            for (Map.Entry<String, String> entry : command.metadata().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    builder.putMetadata(entry.getKey(), entry.getValue());
                    piData.putMetadata(entry.getKey(), entry.getValue());
                }
            }
        }
        builder.setPaymentIntentData(piData.build());

        RequestOptions options = RequestOptions.builder()
                .setApiKey(apiKey)
                .setIdempotencyKey(command.idempotencyKey())
                .setConnectTimeout(5000)
                .setReadTimeout(15000)
                .build();

        try {
            Session session = Session.create(builder.build(), options);
            return toSessionSnapshot(session);
        } catch (StripeException ex) {
            log.warn("Stripe Checkout Session creation failed code={} status={}", ex.getCode(), ex.getStatusCode());
            throw new BadRequestException(
                    "STRIPE_CREATE_CHECKOUT_FAILED",
                    ex.getUserMessage() != null ? ex.getUserMessage() : "Unable to start Stripe Checkout"
            );
        }
    }

    @Override
    public StripeCheckoutSessionSnapshot retrieveCheckoutSession(String sessionId) {
        String apiKey = requireTestSecretKey();
        RequestOptions options = RequestOptions.builder()
                .setApiKey(apiKey)
                .setConnectTimeout(5000)
                .setReadTimeout(15000)
                .build();
        try {
            Session session = Session.retrieve(sessionId, options);
            return toSessionSnapshot(session);
        } catch (StripeException ex) {
            log.warn("Stripe Checkout Session retrieve failed id={} code={}", sessionId, ex.getCode());
            throw new BadRequestException(
                    "STRIPE_SESSION_RETRIEVE_FAILED",
                    "Unable to verify checkout session with Stripe"
            );
        }
    }

    @Override
    public void expireCheckoutSessionQuietly(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return;
        }
        AppProperties.Stripe stripe = appProperties.payment().stripe();
        if (stripe == null || !StringUtils.hasText(stripe.secretKey())) {
            return;
        }
        if (stripe.secretKey().trim().startsWith("sk_live_")) {
            return;
        }
        RequestOptions options = RequestOptions.builder()
                .setApiKey(stripe.secretKey().trim())
                .setConnectTimeout(5000)
                .setReadTimeout(10000)
                .build();
        try {
            Session session = Session.retrieve(sessionId, options);
            if ("open".equalsIgnoreCase(session.getStatus())) {
                session.expire(options);
                log.info("Expired Stripe Checkout Session id={} after hold release/expiry", sessionId);
            }
        } catch (StripeException ex) {
            log.warn("Best-effort expire failed for Stripe Checkout Session id={} code={}", sessionId, ex.getCode());
        }
    }

    @Override
    public StripeRefundResult createStripeRefund(String paymentIntentId, long amountPaise, String idempotencyKey, String reason) {
        StripeRefundSnapshot snap = createRefund(paymentIntentId, amountPaise, idempotencyKey, reason);
        return new StripeRefundResult(snap.id(), snap.status(), snap.amountPaise(), snap.currency(), snap.failureReason());
    }

    @Override
    public StripeRefundSnapshot createRefund(String paymentIntentId, long amountPaise, String idempotencyKey, String reason) {
        String apiKey = requireTestSecretKey();
        RefundCreateParams.Builder builder = RefundCreateParams.builder()
                .setPaymentIntent(paymentIntentId)
                .setAmount(amountPaise);
        if (StringUtils.hasText(reason)) {
            builder.putMetadata("cinepulse_reason", reason.length() > 200 ? reason.substring(0, 200) : reason);
        }
        RequestOptions options = RequestOptions.builder()
                .setApiKey(apiKey)
                .setIdempotencyKey(idempotencyKey)
                .setConnectTimeout(5000)
                .setReadTimeout(15000)
                .build();
        try {
            Refund refund = Refund.create(builder.build(), options);
            return new StripeRefundSnapshot(
                    refund.getId(),
                    refund.getStatus(),
                    refund.getAmount() == null ? 0L : refund.getAmount(),
                    refund.getCurrency(),
                    refund.getFailureReason()
            );
        } catch (StripeException ex) {
            log.warn("Stripe refund failed pi={} code={} status={}", paymentIntentId, ex.getCode(), ex.getStatusCode());
            return new StripeRefundSnapshot(
                    null,
                    "failed",
                    amountPaise,
                    "inr",
                    ex.getMessage() != null ? ex.getMessage() : "Stripe refund failed"
            );
        }
    }

    @Override
    public VerifiedWebhookEvent verifyWebhookEvent(byte[] rawPayload, String signatureHeader) {
        AppProperties.Stripe stripe = appProperties.payment().stripe();
        if (stripe == null || !StringUtils.hasText(stripe.webhookSecret())) {
            throw new ForbiddenException("STRIPE_NOT_CONFIGURED", "Stripe webhook secret is not configured");
        }
        if (rawPayload == null || rawPayload.length == 0 || !StringUtils.hasText(signatureHeader)) {
            throw new ForbiddenException("INVALID_STRIPE_SIGNATURE", "Missing Stripe webhook payload or signature header");
        }
        final Event event;
        try {
            event = Webhook.constructEvent(
                    new String(rawPayload, StandardCharsets.UTF_8),
                    signatureHeader.trim(),
                    stripe.webhookSecret().trim()
            );
        } catch (SignatureVerificationException ex) {
            throw new ForbiddenException("INVALID_STRIPE_SIGNATURE", "Invalid Stripe webhook signature");
        }

        String paymentIntentId = extractPaymentIntentId(event);
        String checkoutSessionId = extractCheckoutSessionId(event);
        String paymentStatus = extractCheckoutPaymentStatus(event);
        return new VerifiedWebhookEvent(event.getId(), event.getType(), paymentIntentId, checkoutSessionId, paymentStatus);
    }

    private static String extractCheckoutSessionId(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        if (deserializer.getObject().isPresent()) {
            StripeObject obj = deserializer.getObject().get();
            if (obj instanceof Session s) {
                return s.getId();
            }
        }
        String rawJson = deserializer.getRawJson();
        if (StringUtils.hasText(rawJson)) {
            int idx = rawJson.indexOf("\"id\"");
            if (idx >= 0) {
                int colon = rawJson.indexOf(':', idx);
                int q1 = rawJson.indexOf('"', colon + 1);
                int q2 = q1 >= 0 ? rawJson.indexOf('"', q1 + 1) : -1;
                if (q1 >= 0 && q2 > q1) {
                    String candidate = rawJson.substring(q1 + 1, q2);
                    if (candidate.startsWith("cs_")) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    private static String extractCheckoutPaymentStatus(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        if (deserializer.getObject().isPresent() && deserializer.getObject().get() instanceof Session s) {
            return s.getPaymentStatus();
        }
        return null;
    }

    private static StripeCheckoutSessionSnapshot toSessionSnapshot(Session s) {
        return new StripeCheckoutSessionSnapshot(
                s.getId(),
                s.getUrl(),
                s.getStatus(),
                s.getPaymentStatus(),
                s.getPaymentIntent(),
                s.getAmountTotal() == null ? 0L : s.getAmountTotal(),
                s.getCurrency(),
                s.getMetadata() == null ? Map.of() : s.getMetadata()
        );
    }

    private static String extractPaymentIntentId(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        if (deserializer.getObject().isPresent()) {
            StripeObject obj = deserializer.getObject().get();
            if (obj instanceof PaymentIntent pi) {
                return pi.getId();
            }
        }
        String rawJson = deserializer.getRawJson();
        if (StringUtils.hasText(rawJson)) {
            int idx = rawJson.indexOf("\"id\"");
            if (idx >= 0) {
                int colon = rawJson.indexOf(':', idx);
                int q1 = rawJson.indexOf('"', colon + 1);
                int q2 = q1 >= 0 ? rawJson.indexOf('"', q1 + 1) : -1;
                if (q1 >= 0 && q2 > q1) {
                    String candidate = rawJson.substring(q1 + 1, q2);
                    if (candidate.startsWith("pi_")) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    private String requireTestSecretKey() {
        AppProperties.Stripe stripe = appProperties.payment().stripe();
        if (stripe == null || !StringUtils.hasText(stripe.secretKey())) {
            throw new IllegalStateException("STRIPE_SECRET_KEY is not configured");
        }
        String key = stripe.secretKey().trim();
        if (key.startsWith("sk_live_") || !key.startsWith("sk_test_")) {
            throw new IllegalStateException("Only Stripe test keys (sk_test_) are permitted");
        }
        return key;
    }

    private static StripeIntentSnapshot toSnapshot(PaymentIntent pi) {
        String lastError = pi.getLastPaymentError() != null ? pi.getLastPaymentError().getMessage() : null;
        return new StripeIntentSnapshot(
                pi.getId(),
                pi.getClientSecret(),
                pi.getStatus(),
                pi.getAmount() == null ? 0L : pi.getAmount(),
                pi.getCurrency(),
                lastError
        );
    }
}
