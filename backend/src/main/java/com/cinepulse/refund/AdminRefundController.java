package com.cinepulse.refund;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import com.cinepulse.refund.RefundDtos.AdminRefundDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative refund tracking and retry endpoints ({@code ROLE_ADMIN}).
 */
@RestController
@RequestMapping("/api/v1/admin/refunds")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminRefundController {

    private final RefundService refundService;

    public AdminRefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminRefundDto>> listRefunds(
            @RequestParam(name = "refundStatus", required = false) String refundStatus,
            @RequestParam(name = "refundMode", required = false) String refundMode,
            @RequestParam(name = "bookingId", required = false) Long bookingId,
            @RequestParam(name = "refundRef", required = false) String refundRef,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(refundService.listAdminRefunds(refundStatus, refundMode, bookingId, refundRef, page, size));
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<AdminRefundDto> retryRefund(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        return ResponseEntity.ok(refundService.retryRefund(actor.uid(), id));
    }
}
