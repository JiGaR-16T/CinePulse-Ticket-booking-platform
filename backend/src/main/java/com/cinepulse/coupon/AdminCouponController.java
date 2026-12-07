package com.cinepulse.coupon;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import com.cinepulse.coupon.CouponDtos.AdminCouponDto;
import com.cinepulse.coupon.CouponDtos.AdminCouponRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative coupon management endpoints ({@code ROLE_ADMIN}).
 */
@RestController
@RequestMapping("/api/v1/admin/coupons")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminCouponController {

    private final CouponService couponService;

    public AdminCouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminCouponDto>> listCoupons(
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "isActive", required = false) Boolean isActive,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(couponService.listAdminCoupons(search, isActive, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminCouponDto> getCoupon(@PathVariable("id") long id) {
        return ResponseEntity.ok(couponService.getAdminCoupon(id));
    }

    @PostMapping
    public ResponseEntity<AdminCouponDto> createCoupon(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody AdminCouponRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(couponService.createCoupon(actor.uid(), request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<AdminCouponDto> updateCoupon(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody AdminCouponRequest request
    ) {
        return ResponseEntity.ok(couponService.updateCoupon(actor.uid(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCoupon(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        couponService.deleteCoupon(actor.uid(), id);
        return ResponseEntity.noContent().build();
    }
}
