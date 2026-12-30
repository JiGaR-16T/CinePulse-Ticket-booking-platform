package com.cinepulse.payment;

import com.cinepulse.common.PageResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Administrator read-only simulated payments endpoint ({@code /api/v1/admin/payments}).
 */
@RestController
@RequestMapping("/api/v1/admin/payments")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminPaymentController {

    private final AdminPaymentService adminPaymentService;

    public AdminPaymentController(AdminPaymentService adminPaymentService) {
        this.adminPaymentService = adminPaymentService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminPaymentDto>> listPayments(
            @RequestParam(name = "paymentStatus", required = false) String paymentStatus,
            @RequestParam(name = "paymentMode", required = false) String paymentMode,
            @RequestParam(name = "method", required = false) String method,
            @RequestParam(name = "transactionRef", required = false) String transactionRef,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(adminPaymentService.listAdminPayments(
                paymentStatus,
                paymentMode,
                method,
                transactionRef,
                from,
                to,
                page,
                size
        ));
    }
}
