package com.cinepulse.admin;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.PageResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Read-only audit log query service sanitizing sensitive keys ({@code token}, {@code secret},
 * {@code password}, {@code lease}, {@code authorization}) and PII patterns before returning responses.
 */
@Service
@Profile("!foundation-smoke")
public class AuditLogQueryService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_DATE_RANGE_DAYS = 366;
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };
    private static final Pattern ACTION_FILTER_PATTERN = Pattern.compile("^[A-Za-z0-9_.:-]+$");
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._\\-+/=]+");
    private static final Pattern RAW_E164_PATTERN = Pattern.compile("\\+[1-9]\\d{7,14}");

    private static final String BASE_FROM = """
            FROM public.audit_logs al
            LEFT JOIN public.users u ON u.id = al.actor_user_id
            WHERE 1 = 1
            """;

    private static final String COUNT_SQL = "SELECT COUNT(*) " + BASE_FROM;

    private static final String SELECT_SQL = """
            SELECT al.id, al.actor_user_id, u.email AS actor_email, al.action,
                   al.entity_type, al.entity_id, al.provider_message_id,
                   al.webhook_status, al.provider_event_at, al.biz_opaque_ref,
                   al.event_dedup_key, al.details, al.created_at
            """ + BASE_FROM;

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;
    private final TransactionTemplate readOnlyTx;

    public AuditLogQueryService(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    public PageResponse<AuditLogDto> listAuditLogs(
            Long actorUserId,
            String entityType,
            LocalDate from,
            LocalDate to,
            int page,
            int size
    ) {
        return listAuditLogs(actorUserId, null, entityType, from, to, page, size);
    }

    public PageResponse<AuditLogDto> listAuditLogs(
            Long actorUserId,
            String action,
            String entityType,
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
        validateDateRange(from, to);

        String actionPrefix = toUpperActionPrefixPattern(action);
        String cleanEntityType = StringUtils.hasText(entityType)
                ? entityType.trim().toUpperCase(Locale.ROOT)
                : null;

        return readOnlyTx.execute(txStatus -> {
            StringBuilder whereClause = new StringBuilder();
            List<Object> params = new ArrayList<>();

            if (actorUserId != null) {
                whereClause.append(" AND al.actor_user_id = ?");
                params.add(actorUserId);
            }
            if (actionPrefix != null) {
                whereClause.append(" AND UPPER(al.action) LIKE ? ESCAPE '\\'");
                params.add(actionPrefix);
            }
            if (cleanEntityType != null) {
                whereClause.append(" AND al.entity_type = ?");
                params.add(cleanEntityType);
            }
            if (from != null) {
                Instant start = from.atStartOfDay(DEFAULT_ZONE).toInstant();
                whereClause.append(" AND al.created_at >= ?");
                params.add(Timestamp.from(start));
            }
            if (to != null) {
                Instant endExclusive = to.plusDays(1).atStartOfDay(DEFAULT_ZONE).toInstant();
                whereClause.append(" AND al.created_at < ?");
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

            List<AuditLogDto> content = jdbcTemplate.query(
                    SELECT_SQL + whereClause + " ORDER BY al.created_at DESC, al.id DESC LIMIT ? OFFSET ?",
                    (rs, rowNum) -> {
                        Timestamp evTs = rs.getTimestamp("provider_event_at");
                        return new AuditLogDto(
                                rs.getLong("id"),
                                rs.getObject("actor_user_id", Long.class),
                                rs.getString("actor_email"),
                                rs.getString("action"),
                                rs.getString("entity_type"),
                                rs.getObject("entity_id", Long.class),
                                rs.getString("provider_message_id"),
                                rs.getString("webhook_status"),
                                evTs == null ? null : evTs.toInstant(),
                                rs.getString("biz_opaque_ref"),
                                rs.getString("event_dedup_key"),
                                sanitizeDetails(rs.getString("details")),
                                rs.getTimestamp("created_at").toInstant()
                        );
                    },
                    pageParams.toArray()
            );

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(content, page, size, totalElements, totalPages, isLast);
        });
    }

    Map<String, Object> sanitizeDetails(String rawDetails) {
        if (!StringUtils.hasText(rawDetails)) {
            return null;
        }
        try {
            Map<String, Object> parsed = jsonMapper.readValue(rawDetails, MAP_TYPE);
            return sanitizeMap(parsed);
        } catch (RuntimeException ex) {
            return Map.of("summary", sanitizeStringValue(rawDetails));
        }
    }

    private Map<String, Object> sanitizeMap(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return null;
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().toString();
            if (isSensitiveKey(key)) {
                continue;
            }
            Object value = sanitizeObjectValue(entry.getValue());
            sanitized.put(key, value);
        }
        return sanitized.isEmpty() ? null : sanitized;
    }

    private Object sanitizeObjectValue(Object value) {
        if (value instanceof Map<?, ?> nestedMap) {
            return sanitizeMap(nestedMap);
        }
        if (value instanceof List<?> nestedList) {
            List<Object> cleaned = new ArrayList<>(nestedList.size());
            for (Object item : nestedList) {
                cleaned.add(sanitizeObjectValue(item));
            }
            return cleaned;
        }
        if (value instanceof String strVal) {
            return sanitizeStringValue(strVal);
        }
        return value;
    }

    private static boolean isSensitiveKey(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.contains("token")
                || lower.contains("secret")
                || lower.contains("password")
                || lower.contains("lease")
                || lower.contains("authorization");
    }

    private static String sanitizeStringValue(String raw) {
        String s = BEARER_PATTERN.matcher(raw).replaceAll("Bearer [REDACTED]");
        return RAW_E164_PATTERN.matcher(s).replaceAll("[PHONE_REDACTED]");
    }

    private static String toUpperActionPrefixPattern(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 100 || !ACTION_FILTER_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException(
                    "INVALID_ACTION_FILTER",
                    "action filter must contain only alphanumeric, _, ., :, or - characters (max 100)"
            );
        }
        String escaped = trimmed
                .toUpperCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return escaped + "%";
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
}
