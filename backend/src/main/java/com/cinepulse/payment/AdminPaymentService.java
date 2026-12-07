package com.cinepulse.payment;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.common.PaymentMode;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Read-only administrator payments monitor querying simulated {@code MOCK} payment records.
 */
@Service
@Profile("!foundation-smoke")
public class AdminPaymentService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_DATE_RANGE_DAYS = 366;
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");

    private static final String BASE_FROM = """
            FROM public.payments p
            INNER JOIN public.bookings b ON b.id = p.booking_id
            INNER JOIN public.users u ON u.id = b.user_id
            WHERE 1 = 1
            """;

    private static final String COUNT_SQL = "SELECT COUNT(*) " + BASE_FROM;

    private static final String SELECT_SQL = """
            SELECT p.id, p.booking_id, b.booking_reference, b.user_id,
                   u.name AS user_name, u.email AS user_email,
                   p.amount, p.payment_status, p.payment_method, p.payment_mode,
                   p.provider_code, p.transaction_ref, p.created_at, p.paid_at
            """ + BASE_FROM;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate readOnlyTx;

    public AdminPaymentService(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    public PageResponse<AdminPaymentDto> listAdminPayments(
            String statusParam,
            String methodParam,
            LocalDate from,
            LocalDate to,
            int page,
            int size
    ) {
        return listAdminPayments(statusParam, null, methodParam, null, from, to, page, size);
    }

    public PageResponse<AdminPaymentDto> listAdminPayments(
            String statusParam,
            String paymentModeParam,
            String methodParam,
            String transactionRefParam,
            LocalDate from,
            LocalDate to,
            int page,
            int size
    ) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException(
                    "INVALID_PAGINATION",
                    "page must be >= 0 and size must be between 1 and " + MAX_PAGE_SIZE
            );
        }
        PaymentStatus statusFilter = parseEnumOptional(statusParam, PaymentStatus.class, "INVALID_PAYMENT_STATUS");
        PaymentMode modeFilter = parsePaymentMode(paymentModeParam);
        PaymentMethod methodFilter = parseEnumOptional(methodParam, PaymentMethod.class, "INVALID_PAYMENT_METHOD");
        String txRefPrefix = toLowerPrefixPattern(transactionRefParam);
        validateDateRange(from, to);

        return readOnlyTx.execute(txStatus -> {
            StringBuilder whereClause = new StringBuilder();
            List<Object> params = new ArrayList<>();

            if (statusFilter != null) {
                whereClause.append(" AND p.payment_status = ?");
                params.add(statusFilter.name());
            }
            if (modeFilter != null) {
                whereClause.append(" AND p.payment_mode = ?");
                params.add(modeFilter.name());
            }
            if (methodFilter != null) {
                whereClause.append(" AND p.payment_method = ?");
                params.add(methodFilter.name());
            }
            if (txRefPrefix != null) {
                whereClause.append(" AND LOWER(p.transaction_ref) LIKE ? ESCAPE '\\'");
                params.add(txRefPrefix);
            }
            if (from != null) {
                Instant start = from.atStartOfDay(DEFAULT_ZONE).toInstant();
                whereClause.append(" AND p.created_at >= ?");
                params.add(Timestamp.from(start));
            }
            if (to != null) {
                Instant endExclusive = to.plusDays(1).atStartOfDay(DEFAULT_ZONE).toInstant();
                whereClause.append(" AND p.created_at < ?");
                params.add(Timestamp.from(endExclusive));
            }

            Long total = jdbcTemplate.queryForObject(
                    COUNT_SQL + whereClause,
                    Long.class,
                    params.toArray()
            );
            long totalElements = total == null ? 0L : total;
            if (totalElements == 0) {
                return new PageResponse<>(List.of(), page, size, 0L, 0, true);
            }

            List<Object> pageParams = new ArrayList<>(params);
            pageParams.add(size);
            pageParams.add((long) page * size);

            List<AdminPaymentDto> content = jdbcTemplate.query(
                    SELECT_SQL + whereClause + " ORDER BY p.created_at DESC, p.id DESC LIMIT ? OFFSET ?",
                    (rs, rowNum) -> {
                        Timestamp paidTs = rs.getTimestamp("paid_at");
                        return new AdminPaymentDto(
                                rs.getLong("id"),
                                rs.getLong("booking_id"),
                                rs.getString("booking_reference"),
                                rs.getLong("user_id"),
                                rs.getString("user_name"),
                                rs.getString("user_email"),
                                rs.getBigDecimal("amount").setScale(2, RoundingMode.HALF_UP),
                                PaymentStatus.valueOf(rs.getString("payment_status")),
                                PaymentMethod.valueOf(rs.getString("payment_method")),
                                PaymentMode.valueOf(rs.getString("payment_mode")),
                                rs.getString("provider_code"),
                                rs.getString("transaction_ref"),
                                rs.getTimestamp("created_at").toInstant(),
                                paidTs == null ? null : paidTs.toInstant()
                        );
                    },
                    pageParams.toArray()
            );

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(content, page, size, totalElements, totalPages, isLast);
        });
    }

    private static void validateDateRange(LocalDate from, LocalDate to) {
        if (from != null && to != null) {
            if (from.isAfter(to)) {
                throw new BadRequestException("INVALID_DATE_RANGE", "from date must not be after to date");
            }
            if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DATE_RANGE_DAYS) {
                throw new BadRequestException(
                        "DATE_RANGE_TOO_LARGE",
                        "Date range must not exceed " + MAX_DATE_RANGE_DAYS + " days"
                );
            }
        }
    }

    private static PaymentMode parsePaymentMode(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim().toUpperCase(Locale.ROOT);
        if (!PaymentMode.MOCK.name().equals(trimmed)) {
            throw new BadRequestException("INVALID_PAYMENT_MODE", "Only MOCK paymentMode is supported");
        }
        return PaymentMode.MOCK;
    }

    private static String toLowerPrefixPattern(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 64) {
            throw new BadRequestException("INVALID_TRANSACTION_REF", "transactionRef must not exceed 64 characters");
        }
        String escaped = trimmed
                .toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return escaped + "%";
    }

    private static <E extends Enum<E>> E parseEnumOptional(String raw, Class<E> enumClass, String errorCode) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return Enum.valueOf(enumClass, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(errorCode, "Invalid filter value: " + raw);
        }
    }
}
