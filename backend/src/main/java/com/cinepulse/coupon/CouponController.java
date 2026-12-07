package com.cinepulse.coupon;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.coupon.CouponDtos.CouponPublicDto;
import com.cinepulse.coupon.CouponDtos.CouponValidateRequest;
import com.cinepulse.coupon.CouponDtos.CouponValidateResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Public promotional offers listing ({@code GET /api/v1/offers}) and authenticated
 * checkout coupon preview validation ({@code POST /api/v1/coupons/validate}).
 */
@RestController
@RequestMapping("/api/v1")
@Profile("!foundation-smoke")
public class CouponController {

    private final CouponService couponService;

    public CouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @GetMapping("/offers")
    public ResponseEntity<List<CouponPublicDto>> listOffers() {
        return ResponseEntity.ok(couponService.listActiveOffers());
    }

    @PostMapping("/coupons/validate")
    public ResponseEntity<CouponValidateResponse> validateCoupon(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CouponValidateRequest request
    ) {
        return ResponseEntity.ok(couponService.preview(principal.uid(), request));
    }
}
