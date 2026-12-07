package com.cinepulse.coupon;

import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.config.AppProperties;
import com.cinepulse.coupon.CouponDtos.AdminCouponDto;
import com.cinepulse.coupon.CouponDtos.AdminCouponRequest;
import com.cinepulse.coupon.CouponDtos.CouponPublicDto;
import com.cinepulse.coupon.CouponDtos.CouponValidateRequest;
import com.cinepulse.coupon.CouponDtos.CouponValidateResponse;
import com.cinepulse.pricing.PricingService;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Manages public promotional offers, non-mutating coupon preview validation,
 * atomic settlement consumption (Step 5 of {@code PaymentService}), and admin coupon CRUD.
 * Reads {@code public.bookings} via {@link JdbcTemplate} to keep the module DAG cycle-free.
 */
@Service
@Profile("!foundation-smoke")
public class CouponService {

    private static final int MAX_ADMIN_PAGE_SIZE = 50;
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private static final String BOOKING_PREVIEW_SQL = """
            SELECT user_id, status, hold_expires_at, ticket_subtotal
            FROM public.bookings
            WHERE id = ?
            """;

    private static final String COUPON_REFERENCED_BY_BOOKING_SQL = """
            SELECT EXISTS (SELECT 1 FROM public.bookings WHERE coupon_id = ?)
            """;

    private final CouponRepository couponRepository;
    private final CouponUsageRepository couponUsageRepository;
    private final PricingService pricingService;
    private final AppProperties appProperties;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate readOnlyTx;

    public CouponService(
            CouponRepository couponRepository,
            CouponUsageRepository couponUsageRepository,
            PricingService pricingService,
            AppProperties appProperties,
            AuditService auditService,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager
    ) {
        this.couponRepository = couponRepository;
        this.couponUsageRepository = couponUsageRepository;
        this.pricingService = pricingService;
        this.appProperties = appProperties;
        this.auditService = auditService;
        this.jdbcTemplate = jdbcTemplate;

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    public record CouponDiscountComputation(
            Coupon coupon,
            BigDecimal discountAmount,
            BigDecimal finalTotal
    ) {
    }

    private record BookingPreviewSnapshot(
            long userId,
            String status,
            Instant holdExpiresAt,
            BigDecimal ticketSubtotal
    ) {
    }

    /**
     * Returns currently active, non-expired coupons with remaining global quota,
     * omitting internal usage counters and limits.
     */
    public List<CouponPublicDto> listActiveOffers() {
        return readOnlyTx.execute(status -> {
            Instant dbNow = couponRepository.selectDbNow();
            return couponRepository.findActiveOffers(dbNow).stream()
                    .map(CouponService::toPublicDto)
                    .toList();
        });
    }

    /**
     * Non-mutating checkout coupon preview against an active {@code HOLD} booking owned by {@code userId}.
     * Never increments {@code coupons.used_count} or inserts {@code coupon_usage}.
     */
    public CouponValidateResponse preview(long userId, CouponValidateRequest request) {
        if (request == null || request.bookingId() == null || request.bookingId() <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }
        if (!StringUtils.hasText(request.code())) {
            throw new BadRequestException("INVALID_COUPON_CODE", "Coupon code is required");
        }
        String normalizedCode = request.code().trim();

        return readOnlyTx.execute(status -> {
            Instant dbNow = couponRepository.selectDbNow();
            BookingPreviewSnapshot booking = loadBookingPreviewSnapshot(request.bookingId());

            if (booking.userId() != userId) {
                throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
            }
            if (!"HOLD".equals(booking.status())) {
                if ("EXPIRED".equals(booking.status())) {
                    throw new ConflictException("HOLD_EXPIRED", "Your seat hold has expired");
                }
                throw new ConflictException(
                        "BOOKING_NOT_IN_HOLD",
                        "Coupons can only be previewed for bookings in HOLD status"
                );
            }
            if (booking.holdExpiresAt() == null || !booking.holdExpiresAt().isAfter(dbNow)) {
                throw new ConflictException("HOLD_EXPIRED", "Your seat hold has expired");
            }

            Coupon coupon = couponRepository.findByCodeIgnoreCase(normalizedCode)
                    .orElseThrow(() -> new NotFoundException("COUPON_NOT_FOUND", "Coupon code not found"));

            BigDecimal convenienceFee = pricingService.calculateConvenienceFee(
                    booking.ticketSubtotal(),
                    appProperties.booking().convenienceFeeRate(),
                    appProperties.booking().convenienceFeeMaxInr()
            );

            CouponDiscountComputation computed = validateAndComputeInternal(
                    coupon,
                    userId,
                    booking.ticketSubtotal(),
                    convenienceFee,
                    dbNow,
                    true
            );

            return new CouponValidateResponse(
                    true,
                    coupon.getCode(),
                    computed.discountAmount(),
                    computed.finalTotal(),
                    "Coupon " + coupon.getCode() + " applied (savings ₹" + computed.discountAmount().toPlainString() + ")"
            );
        });
    }

    /**
     * Validates a pessimistic-locked {@link Coupon} during payment settlement (global lock order step 1/2).
     * Throws {@link ConflictException} (HTTP 409) on eligibility or quota failures.
     */
    @Transactional
    public CouponDiscountComputation validateAndComputeForSettlement(
            Coupon lockedCoupon,
            long userId,
            BigDecimal ticketSubtotal,
            BigDecimal convenienceFee,
            Instant dbNow
    ) {
        return validateAndComputeInternal(lockedCoupon, userId, ticketSubtotal, convenienceFee, dbNow, false);
    }

    /**
     * Atomically consumes one redemption on a locked {@link Coupon} row during payment Step 5.
     * Re-checks eligibility and per-user limits under lock before incrementing {@code used_count}
     * and inserting the {@code coupon_usage} ledger row.
     */
    @Transactional
    public void consumeLockedCoupon(
            Coupon lockedCoupon,
            long userId,
            long bookingId,
            BigDecimal discountAmount,
            Instant dbNow
    ) {
        if (lockedCoupon == null) {
            throw new IllegalArgumentException("lockedCoupon must not be null");
        }
        if (lockedCoupon.getUsedCount() >= lockedCoupon.getUsageLimit()) {
            throw new ConflictException("COUPON_LIMIT_REACHED", "Coupon global usage limit reached");
        }
        long userUses = couponUsageRepository.countByCouponIdAndUserId(lockedCoupon.getId(), userId);
        if (userUses >= lockedCoupon.getMaxUsesPerUser()) {
            throw new ConflictException(
                    "COUPON_USER_LIMIT_REACHED",
                    "You have reached the maximum allowed uses for this coupon"
            );
        }

        int updated = couponRepository.incrementUsedCountIfAvailable(lockedCoupon.getId());
        if (updated != 1) {
            throw new ConflictException("COUPON_LIMIT_REACHED", "Coupon global usage limit reached");
        }

        couponUsageRepository.saveAndFlush(new CouponUsage(
                lockedCoupon,
                userId,
                bookingId,
                discountAmount,
                dbNow
        ));
    }

    public PageResponse<AdminCouponDto> listAdminCoupons(String search, Boolean isActive, int page, int size) {
        validatePagination(page, size);
        String pattern = toLowerLikePattern(search);
        return readOnlyTx.execute(status -> {
            Page<Coupon> result = couponRepository.findAdminCoupons(isActive, pattern, PageRequest.of(page, size));
            List<AdminCouponDto> content = result.getContent().stream()
                    .map(CouponService::toAdminDto)
                    .toList();
            return new PageResponse<>(
                    content,
                    result.getNumber(),
                    result.getSize(),
                    result.getTotalElements(),
                    result.getTotalPages(),
                    result.isLast()
            );
        });
    }

    public AdminCouponDto getAdminCoupon(long id) {
        if (id <= 0) {
            throw new BadRequestException("INVALID_COUPON_ID", "Coupon id must be positive");
        }
        return readOnlyTx.execute(status -> couponRepository.findById(id)
                .map(CouponService::toAdminDto)
                .orElseThrow(() -> new NotFoundException("COUPON_NOT_FOUND", "Coupon not found")));
    }

    @Transactional
    public AdminCouponDto createCoupon(long actorAdminId, AdminCouponRequest request) {
        validateAdminCouponRules(request);
        if (couponRepository.existsByCodeIgnoreCase(request.code())) {
            throw new ConflictException("DUPLICATE_COUPON", "A coupon with code " + request.code() + " already exists");
        }

        Coupon coupon = new Coupon(
                request.code(),
                request.description(),
                request.discountType(),
                request.discountValue().setScale(2, RoundingMode.HALF_UP),
                request.maxDiscount() == null ? null : request.maxDiscount().setScale(2, RoundingMode.HALF_UP),
                request.minOrderAmount().setScale(2, RoundingMode.HALF_UP),
                request.validFrom(),
                request.validUntil(),
                request.usageLimit(),
                request.maxUsesPerUser(),
                Boolean.TRUE.equals(request.isActive())
        );

        Coupon saved = couponRepository.saveAndFlush(coupon);
        auditService.record(
                actorAdminId,
                "ADMIN_COUPON_CREATE",
                "COUPON",
                saved.getId(),
                Map.of(
                        "code", saved.getCode(),
                        "discountType", saved.getDiscountType().name(),
                        "discountValue", saved.getDiscountValue().toPlainString(),
                        "usageLimit", saved.getUsageLimit(),
                        "isActive", saved.isActive()
                )
        );
        return toAdminDto(saved);
    }

    @Transactional
    public AdminCouponDto updateCoupon(long actorAdminId, long id, AdminCouponRequest request) {
        if (id <= 0) {
            throw new BadRequestException("INVALID_COUPON_ID", "Coupon id must be positive");
        }
        validateAdminCouponRules(request);

        Coupon coupon = couponRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("COUPON_NOT_FOUND", "Coupon not found"));

        if (couponRepository.existsByCodeIgnoreCaseAndIdNot(request.code(), id)) {
            throw new ConflictException("DUPLICATE_COUPON", "A coupon with code " + request.code() + " already exists");
        }
        if (request.usageLimit() < coupon.getUsedCount()) {
            throw new BadRequestException(
                    "USAGE_LIMIT_BELOW_USED_COUNT",
                    "usageLimit cannot be lower than current usedCount (" + coupon.getUsedCount() + ")"
            );
        }

        coupon.updateDetails(
                request.code(),
                request.description(),
                request.discountType(),
                request.discountValue().setScale(2, RoundingMode.HALF_UP),
                request.maxDiscount() == null ? null : request.maxDiscount().setScale(2, RoundingMode.HALF_UP),
                request.minOrderAmount().setScale(2, RoundingMode.HALF_UP),
                request.validFrom(),
                request.validUntil(),
                request.usageLimit(),
                request.maxUsesPerUser(),
                Boolean.TRUE.equals(request.isActive())
        );

        Coupon saved = couponRepository.saveAndFlush(coupon);
        auditService.record(
                actorAdminId,
                "ADMIN_COUPON_UPDATE",
                "COUPON",
                saved.getId(),
                Map.of(
                        "code", saved.getCode(),
                        "discountType", saved.getDiscountType().name(),
                        "discountValue", saved.getDiscountValue().toPlainString(),
                        "usageLimit", saved.getUsageLimit(),
                        "isActive", saved.isActive()
                )
        );
        return toAdminDto(saved);
    }

    @Transactional
    public void deleteCoupon(long actorAdminId, long id) {
        if (id <= 0) {
            throw new BadRequestException("INVALID_COUPON_ID", "Coupon id must be positive");
        }
        Coupon coupon = couponRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("COUPON_NOT_FOUND", "Coupon not found"));

        if (couponUsageRepository.existsByCouponId(id) || isCouponReferencedByBooking(id)) {
            throw new ConflictException(
                    "COUPON_IN_USE",
                    "Coupon has redemptions or booking references and cannot be deleted; deactivate it instead"
            );
        }

        String code = coupon.getCode();
        couponRepository.delete(coupon);
        couponRepository.flush();

        auditService.record(
                actorAdminId,
                "ADMIN_COUPON_DELETE",
                "COUPON",
                id,
                Map.of("code", code)
        );
    }

    private BookingPreviewSnapshot loadBookingPreviewSnapshot(long bookingId) {
        List<BookingPreviewSnapshot> rows = jdbcTemplate.query(
                BOOKING_PREVIEW_SQL,
                (rs, rowNum) -> {
                    Timestamp expiresTs = rs.getTimestamp("hold_expires_at");
                    return new BookingPreviewSnapshot(
                            rs.getLong("user_id"),
                            rs.getString("status"),
                            expiresTs == null ? null : expiresTs.toInstant(),
                            rs.getBigDecimal("ticket_subtotal")
                    );
                },
                bookingId
        );
        if (rows.isEmpty()) {
            throw new NotFoundException("BOOKING_NOT_FOUND", "Booking not found");
        }
        return rows.getFirst();
    }

    private boolean isCouponReferencedByBooking(long couponId) {
        Boolean exists = jdbcTemplate.queryForObject(COUPON_REFERENCED_BY_BOOKING_SQL, Boolean.class, couponId);
        return Boolean.TRUE.equals(exists);
    }

    private CouponDiscountComputation validateAndComputeInternal(
            Coupon coupon,
            long userId,
            BigDecimal ticketSubtotal,
            BigDecimal convenienceFee,
            Instant dbNow,
            boolean previewMode
    ) {
        if (!coupon.isActive()) {
            throw ruleViolation(previewMode, "COUPON_INACTIVE", "Coupon is inactive");
        }
        if (dbNow.isBefore(coupon.getValidFrom())) {
            throw ruleViolation(previewMode, "COUPON_NOT_APPLICABLE", "Coupon is not yet active");
        }
        if (dbNow.isAfter(coupon.getValidUntil())) {
            throw ruleViolation(previewMode, "COUPON_EXPIRED", "Coupon has expired");
        }
        if (ticketSubtotal.compareTo(coupon.getMinOrderAmount()) < 0) {
            throw ruleViolation(
                    previewMode,
                    "COUPON_MIN_ORDER_NOT_MET",
                    "Minimum ticket subtotal of ₹" + coupon.getMinOrderAmount().toPlainString() + " required"
            );
        }
        if (coupon.getUsedCount() >= coupon.getUsageLimit()) {
            throw ruleViolation(previewMode, "COUPON_LIMIT_REACHED", "Coupon usage limit reached");
        }
        long userUses = couponUsageRepository.countByCouponIdAndUserId(coupon.getId(), userId);
        if (userUses >= coupon.getMaxUsesPerUser()) {
            throw ruleViolation(
                    previewMode,
                    "COUPON_USER_LIMIT_REACHED",
                    "You have already used this coupon the maximum number of times"
            );
        }

        BigDecimal payableBeforeDiscount = ticketSubtotal.add(convenienceFee).setScale(2, RoundingMode.HALF_UP);
        BigDecimal rawDiscount;
        if (coupon.getDiscountType() == DiscountType.PERCENTAGE) {
            rawDiscount = payableBeforeDiscount
                    .multiply(coupon.getDiscountValue())
                    .divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
        } else {
            rawDiscount = coupon.getDiscountValue().setScale(2, RoundingMode.HALF_UP);
        }

        if (coupon.getMaxDiscount() != null) {
            rawDiscount = rawDiscount.min(coupon.getMaxDiscount().setScale(2, RoundingMode.HALF_UP));
        }

        BigDecimal discountAmount = rawDiscount
                .min(payableBeforeDiscount)
                .max(ZERO_MONEY)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal finalTotal = pricingService.calculateTotalPrice(ticketSubtotal, convenienceFee, discountAmount);

        return new CouponDiscountComputation(coupon, discountAmount, finalTotal);
    }

    private static RuntimeException ruleViolation(boolean previewMode, String code, String message) {
        return previewMode ? new BadRequestException(code, message) : new ConflictException(code, message);
    }

    private static void validateAdminCouponRules(AdminCouponRequest request) {
        if (request == null) {
            throw new BadRequestException("INVALID_COUPON", "Coupon payload is required");
        }
        if (request.discountType() == DiscountType.PERCENTAGE) {
            if (request.discountValue().compareTo(BigDecimal.ONE) < 0
                    || request.discountValue().compareTo(ONE_HUNDRED) > 0) {
                throw new BadRequestException(
                        "INVALID_DISCOUNT_VALUE",
                        "Percentage discountValue must be between 1 and 100"
                );
            }
        } else if (request.discountValue().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("INVALID_DISCOUNT_VALUE", "Flat discountValue must be greater than zero");
        }

        if (request.maxDiscount() != null && request.maxDiscount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_MAX_DISCOUNT", "maxDiscount must be non-negative");
        }
        if (request.minOrderAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_MIN_ORDER_AMOUNT", "minOrderAmount must be non-negative");
        }
        if (!request.validFrom().isBefore(request.validUntil())) {
            throw new BadRequestException("INVALID_COUPON_WINDOW", "validFrom must be strictly before validUntil");
        }
        if (request.usageLimit() <= 0) {
            throw new BadRequestException("INVALID_USAGE_LIMIT", "usageLimit must be greater than zero");
        }
        if (request.maxUsesPerUser() <= 0) {
            throw new BadRequestException("INVALID_MAX_USES_PER_USER", "maxUsesPerUser must be greater than zero");
        }
    }

    private static CouponPublicDto toPublicDto(Coupon coupon) {
        String discountDescription = formatDiscountDescription(coupon);
        return new CouponPublicDto(
                coupon.getId(),
                coupon.getCode(),
                coupon.getDescription(),
                coupon.getDiscountType(),
                coupon.getDiscountValue(),
                coupon.getMaxDiscount(),
                discountDescription,
                coupon.getMinOrderAmount(),
                coupon.getValidFrom(),
                coupon.getValidUntil()
        );
    }

    private static String formatDiscountDescription(Coupon coupon) {
        if (coupon.getDiscountType() == DiscountType.PERCENTAGE) {
            String pct = coupon.getDiscountValue().stripTrailingZeros().toPlainString() + "% OFF";
            if (coupon.getMaxDiscount() != null) {
                return pct + " (up to ₹" + coupon.getMaxDiscount().toPlainString() + ")";
            }
            return pct;
        }
        return "FLAT ₹" + coupon.getDiscountValue().toPlainString() + " OFF";
    }

    private static AdminCouponDto toAdminDto(Coupon coupon) {
        return new AdminCouponDto(
                coupon.getId(),
                coupon.getCode(),
                coupon.getDescription(),
                coupon.getDiscountType(),
                coupon.getDiscountValue(),
                coupon.getMaxDiscount(),
                coupon.getMinOrderAmount(),
                coupon.getValidFrom(),
                coupon.getValidUntil(),
                coupon.getUsageLimit(),
                coupon.getUsedCount(),
                coupon.getMaxUsesPerUser(),
                coupon.isActive()
        );
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_ADMIN_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PAGINATION", "size must be between 1 and " + MAX_ADMIN_PAGE_SIZE);
        }
    }

    private static String toLowerLikePattern(String search) {
        if (!StringUtils.hasText(search)) {
            return null;
        }
        String escaped = search.trim()
                .toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
