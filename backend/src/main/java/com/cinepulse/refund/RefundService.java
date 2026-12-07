package com.cinepulse.refund;

import com.cinepulse.booking.Booking;
import com.cinepulse.booking.BookingRepository;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.payment.Payment;
import com.cinepulse.payment.PaymentRepository;
import com.cinepulse.payment.PaymentStatus;
import com.cinepulse.refund.RefundDtos.AdminRefundDto;
import com.cinepulse.refund.RefundDtos.CancellationRefundResult;
import com.cinepulse.refund.RefundProvider.RefundExecutionResult;
import com.cinepulse.user.User;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Full-refund service enforcing the Section 6 {@code INITIATED}-first state machine,
 * exact payment-amount equality, Test #71 zero-amount bypass, and Section 9.2 global lock order
 * ({@code payments -> refunds}).
 */
@Service
@Profile("!foundation-smoke")
public class RefundService {

    public static final String NOT_APPLICABLE_ZERO_AMOUNT = "NOT_APPLICABLE_ZERO_AMOUNT";
    private static final int MAX_PAGE_SIZE = 50;
    private static final char[] CROCKFORD_BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int REF_RANDOM_LEN = 12;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final String SELECT_REFUND_PAYMENT_ID_SQL = """
            SELECT payment_id
            FROM public.refunds
            WHERE id = ?
            """;

    private static final String ADMIN_LIST_SQL = """
            SELECT r.id, r.refund_ref, r.booking_id, b.booking_reference,
                   r.payment_id, p.transaction_ref, u.email AS customer_email,
                   r.refund_mode, r.refund_status, r.amount, r.reason,
                   r.initiated_by_user_id, r.created_at, r.completed_at
            FROM public.refunds r
            INNER JOIN public.bookings b ON b.id = r.booking_id
            INNER JOIN public.payments p ON p.id = r.payment_id
            INNER JOIN public.users u ON u.id = b.user_id
            WHERE 1 = 1
            """;

    private static final String ADMIN_COUNT_SQL = """
            SELECT COUNT(*)
            FROM public.refunds r
            WHERE 1 = 1
            """;

    private final RefundRepository refundRepository;
    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final RefundProvider refundProvider;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate readCommittedTx;
    private final TransactionTemplate readOnlyTx;

    public RefundService(
            RefundRepository refundRepository,
            PaymentRepository paymentRepository,
            BookingRepository bookingRepository,
            RefundProvider refundProvider,
            AuditService auditService,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager
    ) {
        this.refundRepository = refundRepository;
        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.refundProvider = refundProvider;
        this.auditService = auditService;
        this.jdbcTemplate = jdbcTemplate;

        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    /**
     * Executes full MOCK refund inside the caller's locked booking cancellation transaction.
     * Skips creating any {@code refunds} row when {@code payment.amount == 0.00}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CancellationRefundResult executeFullRefundForCancellation(
            Booking booking,
            Payment successPayment,
            User actorUser,
            String reason,
            Instant dbNow
    ) {
        if (successPayment == null || successPayment.getPaymentStatus() != PaymentStatus.SUCCESS) {
            throw new ConflictException(
                    "PAYMENT_NOT_SETTLED",
                    "Cannot issue refund without a settled SUCCESS payment"
            );
        }

        BigDecimal paidAmount = successPayment.getAmount().setScale(2, RoundingMode.HALF_UP);
        if (paidAmount.compareTo(BigDecimal.ZERO) == 0) {
            return new CancellationRefundResult(
                    null,
                    null,
                    PaymentMode.MOCK,
                    NOT_APPLICABLE_ZERO_AMOUNT,
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
            );
        }

        if (refundRepository.existsByPaymentIdAndRefundStatusIn(
                successPayment.getId(),
                List.of(RefundStatus.INITIATED, RefundStatus.PROCESSED))) {
            throw new ConflictException(
                    "REFUND_ALREADY_EXISTS",
                    "An active or processed refund already exists for payment " + successPayment.getId()
            );
        }

        // Strict INITIATED-first persistence matching trg_refunds_enforce_full
        Refund refund = new Refund(
                successPayment,
                booking,
                paidAmount,
                reason,
                generateRefundRef(),
                actorUser,
                dbNow
        );
        refund = refundRepository.saveAndFlush(refund);

        RefundExecutionResult result = refundProvider.process(paidAmount, refund.getRefundRef());
        if (result != null && result.status() == RefundStatus.PROCESSED) {
            refund.markProcessed(dbNow);
        } else {
            refund.markFailed();
        }
        refund = refundRepository.saveAndFlush(refund);

        return new CancellationRefundResult(
                refund.getId(),
                refund.getRefundRef(),
                refund.getRefundMode(),
                refund.getRefundStatus().name(),
                refund.getAmount()
        );
    }

    public PageResponse<AdminRefundDto> listAdminRefunds(
            String refundStatusParam,
            Long bookingId,
            int page,
            int size
    ) {
        return listAdminRefunds(refundStatusParam, null, bookingId, null, page, size);
    }

    public PageResponse<AdminRefundDto> listAdminRefunds(
            String refundStatusParam,
            String refundModeParam,
            Long bookingId,
            String refundRefParam,
            int page,
            int size
    ) {
        validatePagination(page, size);
        RefundStatus statusFilter = parseRefundStatus(refundStatusParam);
        PaymentMode modeFilter = parseRefundMode(refundModeParam);
        if (bookingId != null && bookingId <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }
        String refundRefPrefix = toLowerPrefixPattern(refundRefParam);

        return readOnlyTx.execute(txStatus -> {
            StringBuilder where = new StringBuilder();
            List<Object> params = new ArrayList<>();
            if (statusFilter != null) {
                where.append(" AND r.refund_status = ?");
                params.add(statusFilter.name());
            }
            if (modeFilter != null) {
                where.append(" AND r.refund_mode = ?");
                params.add(modeFilter.name());
            }
            if (bookingId != null) {
                where.append(" AND r.booking_id = ?");
                params.add(bookingId);
            }
            if (refundRefPrefix != null) {
                where.append(" AND LOWER(r.refund_ref) LIKE ? ESCAPE '\\'");
                params.add(refundRefPrefix);
            }

            Long total = jdbcTemplate.queryForObject(
                    ADMIN_COUNT_SQL + where,
                    Long.class,
                    params.toArray()
            );
            long totalElements = total == null ? 0L : total;
            int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / size);

            List<Object> pageParams = new ArrayList<>(params);
            pageParams.add(size);
            pageParams.add((long) page * size);

            List<AdminRefundDto> rows = jdbcTemplate.query(
                    ADMIN_LIST_SQL + where + " ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?",
                    (rs, rowNum) -> {
                        Timestamp completedTs = rs.getTimestamp("completed_at");
                        long initiatedBy = rs.getLong("initiated_by_user_id");
                        return new AdminRefundDto(
                                rs.getLong("id"),
                                rs.getString("refund_ref"),
                                rs.getLong("booking_id"),
                                rs.getString("booking_reference"),
                                rs.getLong("payment_id"),
                                rs.getString("transaction_ref"),
                                rs.getString("customer_email"),
                                PaymentMode.valueOf(rs.getString("refund_mode")),
                                RefundStatus.valueOf(rs.getString("refund_status")),
                                rs.getBigDecimal("amount"),
                                rs.getString("reason"),
                                rs.wasNull() ? null : initiatedBy,
                                rs.getTimestamp("created_at").toInstant(),
                                completedTs == null ? null : completedTs.toInstant()
                        );
                    },
                    pageParams.toArray()
            );

            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(rows, page, size, totalElements, totalPages, isLast);
        });
    }

    /**
     * Retries a {@code FAILED} refund following global lock order ({@code payments -> refunds}).
     */
    public AdminRefundDto retryRefund(long actorAdminId, long refundId) {
        if (refundId <= 0) {
            throw new BadRequestException("INVALID_REFUND_ID", "refundId must be positive");
        }

        return readCommittedTx.execute(txStatus -> {
            List<Long> paymentIds = jdbcTemplate.queryForList(SELECT_REFUND_PAYMENT_ID_SQL, Long.class, refundId);
            if (paymentIds.isEmpty()) {
                throw new NotFoundException("REFUND_NOT_FOUND", "Refund not found");
            }
            long paymentId = paymentIds.getFirst();

            // Global lock order: payments FIRST, then refunds (do not lock bookings here)
            Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                    .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));
            Refund refund = refundRepository.findByIdForUpdate(refundId)
                    .orElseThrow(() -> new NotFoundException("REFUND_NOT_FOUND", "Refund not found"));

            if (refund.getRefundStatus() != RefundStatus.FAILED) {
                throw new ConflictException(
                        "REFUND_NOT_FAILED",
                        "Only FAILED refunds can be retried (current status: " + refund.getRefundStatus() + ")"
                );
            }
            if (refundRepository.existsByPaymentIdAndRefundStatusIn(
                    payment.getId(),
                    List.of(RefundStatus.INITIATED, RefundStatus.PROCESSED))) {
                throw new ConflictException(
                        "REFUND_ALREADY_PROCESSED",
                        "An active or processed refund already exists for payment " + payment.getId()
                );
            }

            RefundExecutionResult result = refundProvider.process(refund.getAmount(), refund.getRefundRef());
            if (result == null || result.status() != RefundStatus.PROCESSED) {
                throw new IllegalStateException("Refund retry did not return PROCESSED outcome");
            }

            Instant dbNow = bookingRepository.selectDbNow();
            refund.markProcessed(dbNow);
            refund = refundRepository.saveAndFlush(refund);

            Map<String, Object> auditDetails = new LinkedHashMap<>();
            auditDetails.put("bookingId", refund.getBooking().getId());
            auditDetails.put("paymentId", payment.getId());
            auditDetails.put("refundRef", refund.getRefundRef());
            auditDetails.put("amount", refund.getAmount().toPlainString());
            auditService.record(actorAdminId, "ADMIN_REFUND_RETRY", "REFUND", refund.getId(), auditDetails);

            return new AdminRefundDto(
                    refund.getId(),
                    refund.getRefundRef(),
                    refund.getBooking().getId(),
                    refund.getBooking().getBookingReference(),
                    payment.getId(),
                    payment.getTransactionRef(),
                    refund.getBooking().getUser().getEmail(),
                    refund.getRefundMode(),
                    refund.getRefundStatus(),
                    refund.getAmount(),
                    refund.getReason(),
                    refund.getInitiatedByUser() == null ? null : refund.getInitiatedByUser().getId(),
                    refund.getCreatedAt(),
                    refund.getCompletedAt()
            );
        });
    }

    private static RefundStatus parseRefundStatus(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return RefundStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_REFUND_STATUS", "Unsupported refundStatus filter: " + raw);
        }
    }

    private static PaymentMode parseRefundMode(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim().toUpperCase(Locale.ROOT);
        if (!PaymentMode.MOCK.name().equals(trimmed)) {
            throw new BadRequestException("INVALID_REFUND_MODE", "Only MOCK refundMode is supported");
        }
        return PaymentMode.MOCK;
    }

    private static String toLowerPrefixPattern(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String escaped = raw.trim()
                .toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return escaped + "%";
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PAGINATION", "size must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    private static String generateRefundRef() {
        char[] out = new char[REF_RANDOM_LEN];
        for (int i = 0; i < REF_RANDOM_LEN; i++) {
            out[i] = CROCKFORD_BASE32[SECURE_RANDOM.nextInt(CROCKFORD_BASE32.length)];
        }
        return "SIM-REF-" + new String(out);
    }
}
