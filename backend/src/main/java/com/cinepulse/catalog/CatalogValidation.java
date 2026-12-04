package com.cinepulse.catalog;

import com.cinepulse.common.BadRequestException;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;

/**
 * Shared validation and safe parameter-normalization utilities for catalog requests.
 */
final class CatalogValidation {

    static final int MAX_PAGE_SIZE = 50;

    private CatalogValidation() {
    }

    static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PAGINATION", "size must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    static String validateOptionalHttpUrl(String rawUrl, String fieldName) {
        if (!StringUtils.hasText(rawUrl)) {
            return null;
        }
        String trimmed = rawUrl.trim();
        final URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_URL", fieldName + " must be a valid HTTP/HTTPS URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || !StringUtils.hasText(uri.getHost())) {
            throw new BadRequestException("INVALID_URL", fieldName + " must use http or https with a valid host");
        }
        return trimmed;
    }

    static String validateIanaRegionZone(String rawZone) {
        if (!StringUtils.hasText(rawZone)) {
            throw new BadRequestException("INVALID_TIMEZONE", "Timezone must be a valid IANA region ID");
        }
        String trimmed = rawZone.trim();
        final ZoneId zoneId;
        try {
            zoneId = ZoneId.of(trimmed);
        } catch (DateTimeException ex) {
            throw new BadRequestException("INVALID_TIMEZONE", "Unknown timezone: " + trimmed);
        }
        String canonical = zoneId.getId();
        if (zoneId instanceof ZoneOffset
                || !canonical.contains("/")
                || canonical.startsWith("GMT")
                || canonical.startsWith("UTC")
                || canonical.startsWith("UT")
                || !ZoneId.getAvailableZoneIds().contains(trimmed)) {
            throw new BadRequestException("INVALID_TIMEZONE", "Timezone must be a valid IANA region ID (offsets rejected)");
        }
        return trimmed;
    }

    static String toLowerLikePattern(String search) {
        if (!StringUtils.hasText(search)) {
            return null;
        }
        return "%" + escapeLikeLiteral(search.trim().toLowerCase(Locale.ROOT)) + "%";
    }

    static String toIlikePattern(String search) {
        if (!StringUtils.hasText(search)) {
            return null;
        }
        return "%" + escapeLikeLiteral(search.trim()) + "%";
    }

    private static String escapeLikeLiteral(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
