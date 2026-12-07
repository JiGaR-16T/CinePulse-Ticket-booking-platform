package com.cinepulse.notification;

import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.RateLimiter;
import com.cinepulse.config.AppProperties;
import com.cinepulse.config.WebhookRawBodyFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Locale;

/**
 * Public signature-protected Meta WhatsApp Cloud API webhook endpoints
 * ({@code GET} verification challenge handshake and {@code POST} raw-byte HMAC-SHA256 callback).
 * Disabled cleanly (returns 404) when {@code WHATSAPP_MODE=MOCK}.
 */
@RestController
@RequestMapping("/api/v1/webhooks/whatsapp")
@Profile("!foundation-smoke")
public class WhatsAppWebhookController {

    private final AppProperties appProperties;
    private final RateLimiter rateLimiter;
    private final WhatsAppWebhookService webhookService;

    public WhatsAppWebhookController(
            AppProperties appProperties,
            RateLimiter rateLimiter,
            WhatsAppWebhookService webhookService
    ) {
        this.appProperties = appProperties;
        this.rateLimiter = rateLimiter;
        this.webhookService = webhookService;
    }

    @GetMapping
    public ResponseEntity<String> verifyWebhook(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String verifyToken,
            @RequestParam(name = "hub.challenge", required = false) String challenge,
            HttpServletRequest request
    ) {
        applyRateLimit(request);
        requireTestWebhookEnabled();

        AppProperties.Whatsapp wa = appProperties.whatsapp();
        if (!"subscribe".equals(mode)
                || !WhatsAppWebhookSignatureVerifier.verifyVerifyToken(wa.verifyToken(), verifyToken)
                || !StringUtils.hasText(challenge)) {
            throw new ForbiddenException("WEBHOOK_VERIFICATION_FAILED", "Invalid webhook verification token or mode");
        }

        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .body(challenge);
    }

    @PostMapping
    public ResponseEntity<Void> receiveWebhook(
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String signatureHeader,
            HttpServletRequest request
    ) throws IOException {
        applyRateLimit(request);
        requireTestWebhookEnabled();

        byte[] rawBody = WebhookRawBodyFilter.getRawBody(request);
        if (rawBody == null) {
            rawBody = request.getInputStream().readAllBytes();
        }

        AppProperties.Whatsapp wa = appProperties.whatsapp();
        if (!WhatsAppWebhookSignatureVerifier.verifySignature(wa.appSecret(), rawBody, signatureHeader)) {
            throw new ForbiddenException("WEBHOOK_SIGNATURE_INVALID", "Invalid or missing X-Hub-Signature-256 header");
        }

        webhookService.ingestAndReconcile(rawBody);
        return ResponseEntity.ok().build();
    }

    private void applyRateLimit(HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        String clientKey = StringUtils.hasText(ip) ? ip : "unknown";
        rateLimiter.check(
                "wa_webhook",
                clientKey,
                appProperties.whatsapp().webhookRateLimitPerMinute(),
                false
        );
    }

    private void requireTestWebhookEnabled() {
        AppProperties.Whatsapp wa = appProperties.whatsapp();
        String mode = wa.mode() == null ? "" : wa.mode().trim().toUpperCase(Locale.ROOT);
        if (!"TEST".equals(mode) || !wa.testEnabled() || wa.liveEnabled()) {
            throw new NotFoundException("WEBHOOK_UNAVAILABLE", "WhatsApp webhook endpoint is not enabled in active mode");
        }
    }
}
