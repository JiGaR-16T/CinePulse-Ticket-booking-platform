package com.cinepulse.payment.youpi;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.CreateYoupiOrderRequest;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.CreateYoupiOrderResponse;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiConfigResponse;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiPaymentStatusResponse;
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
 * Authenticated YouPI PG customer checkout endpoints.
 */
@RestController
@RequestMapping("/api/v1/payments/youpi")
@Profile("!foundation-smoke")
public class YoupiPaymentController {

    private final YoupiPaymentService youpiPaymentService;

    public YoupiPaymentController(YoupiPaymentService youpiPaymentService) {
        this.youpiPaymentService = youpiPaymentService;
    }

    @GetMapping("/config")
    public ResponseEntity<YoupiConfigResponse> getConfig() {
        return ResponseEntity.ok(youpiPaymentService.getClientConfig());
    }

    @PostMapping("/create-order")
    public ResponseEntity<CreateYoupiOrderResponse> createOrder(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateYoupiOrderRequest request
    ) {
        return ResponseEntity.ok(youpiPaymentService.createOrder(principal.uid(), idempotencyKey, request));
    }

    @GetMapping("/{paymentId}")
    public ResponseEntity<YoupiPaymentStatusResponse> getPaymentStatus(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("paymentId") long paymentId
    ) {
        boolean isAdmin = "ADMIN".equals(principal.role());
        return ResponseEntity.ok(youpiPaymentService.getYoupiPaymentStatus(principal.uid(), isAdmin, paymentId));
    }
}
