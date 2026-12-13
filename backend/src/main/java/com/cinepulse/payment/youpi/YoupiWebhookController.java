package com.cinepulse.payment.youpi;

import com.cinepulse.config.WebhookRawBodyFilter;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiWebhookAckResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Signature-verified webhook receiver for YouPI PG V2 lifecycle notifications.
 * Raw request bytes are preserved by {@link WebhookRawBodyFilter}.
 */
@RestController
@RequestMapping("/api/v1/webhooks/youpi")
@Profile("!foundation-smoke")
public class YoupiWebhookController {

    private final YoupiPaymentService youpiPaymentService;

    public YoupiWebhookController(YoupiPaymentService youpiPaymentService) {
        this.youpiPaymentService = youpiPaymentService;
    }

    @PostMapping
    public ResponseEntity<YoupiWebhookAckResponse> receiveWebhook(
            @RequestHeader(name = "X-Gateway-Signature", required = false) String signature,
            @RequestHeader(name = "X-Gateway-Signature-V2", required = false) String signatureV2,
            @RequestHeader(name = "X-Gateway-Delivery-Id", required = false) String deliveryId,
            @RequestHeader(name = "X-Gateway-Timestamp", required = false) String timestamp,
            HttpServletRequest request
    ) throws IOException {
        byte[] rawBody = WebhookRawBodyFilter.getRawBody(request);
        if (rawBody == null) {
            rawBody = request.getInputStream().readAllBytes();
        }
        YoupiWebhookAckResponse ack = youpiPaymentService.handleWebhook(
                rawBody,
                signature,
                signatureV2,
                deliveryId,
                timestamp
        );
        return ResponseEntity.ok(ack);
    }
}
