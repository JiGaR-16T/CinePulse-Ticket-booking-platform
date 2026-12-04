package com.cinepulse.common;

import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Validates HTTP {@code Idempotency-Key} headers as strict canonical UUIDs.
 */
@Component
public class IdempotencyKeyValidator {

    private static final Pattern CANONICAL_UUID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    );

    public UUID requireUuid(String headerValue) {
        if (headerValue == null) {
            throw new BadRequestException("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key header is required");
        }
        String trimmed = headerValue.trim();
        if (!CANONICAL_UUID.matcher(trimmed).matches()) {
            throw new BadRequestException("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key header must be a valid UUID");
        }
        return UUID.fromString(trimmed);
    }
}
