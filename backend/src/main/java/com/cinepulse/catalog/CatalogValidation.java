package com.cinepulse.catalog;

import com.cinepulse.common.BadRequestException;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared validation and safe parameter-normalization utilities for catalog requests.
 */
final class CatalogValidation {

    static final int MAX_PAGE_SIZE = 50;
    static final int MAX_MOVIE_FILTER_PAGE_SIZE = 50;

    private CatalogValidation() {
    }

    static void validatePagination(int page, int size) {
        validatePagination(page, size, MAX_PAGE_SIZE);
    }

    static void validatePagination(int page, int size, int maxSize) {
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "page must be greater than or equal to 0");
        }
        if (size < 1 || size > maxSize) {
            throw new BadRequestException("INVALID_PAGINATION", "size must be between 1 and " + maxSize);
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

    private static final Pattern YOUTUBE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern YOUTUBE_PATH_ID_PATTERN = Pattern.compile("^/(?:embed|shorts|v)/([A-Za-z0-9_-]{11})(?:[/?#].*)?$");

    static String normalizeYoutubeWatchUrl(String rawUrl) {
        if (!StringUtils.hasText(rawUrl)) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (YOUTUBE_ID_PATTERN.matcher(trimmed).matches()) {
            return "https://www.youtube.com/watch?v=" + trimmed;
        }
        final URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        String host = uri.getHost();
        if (!StringUtils.hasText(host)) {
            return null;
        }
        String lowerHost = host.toLowerCase(Locale.ROOT);
        String videoId = null;
        if ("youtu.be".equals(lowerHost) || "www.youtu.be".equals(lowerHost)) {
            String path = uri.getPath();
            if (StringUtils.hasText(path)) {
                String candidate = path.replaceFirst("^/+", "").split("/")[0];
                if (YOUTUBE_ID_PATTERN.matcher(candidate).matches()) {
                    videoId = candidate;
                }
            }
        } else if (lowerHost.endsWith("youtube.com") || lowerHost.endsWith("youtube-nocookie.com")) {
            String path = uri.getPath() == null ? "" : uri.getPath();
            if ("/watch".equals(path) && StringUtils.hasText(uri.getQuery())) {
                for (String pair : uri.getQuery().split("&")) {
                    if (pair.startsWith("v=")) {
                        String candidate = pair.substring(2);
                        if (YOUTUBE_ID_PATTERN.matcher(candidate).matches()) {
                            videoId = candidate;
                            break;
                        }
                    }
                }
            } else {
                Matcher matcher = YOUTUBE_PATH_ID_PATTERN.matcher(path);
                if (matcher.matches()) {
                    videoId = matcher.group(1);
                }
            }
        }
        return videoId != null ? "https://www.youtube.com/watch?v=" + videoId : null;
    }

    static String validateTrailerUrlForAdmin(String rawUrl) {
        if (!StringUtils.hasText(rawUrl)) {
            return null;
        }
        String normalized = normalizeYoutubeWatchUrl(rawUrl);
        if (normalized == null) {
            throw new BadRequestException(
                    "INVALID_TRAILER_URL",
                    "trailerUrl must be a valid YouTube watch/embed/short URL or 11-character video ID"
            );
        }
        return normalized;
    }

    public static String buildYoutubeSearchUrl(String movieTitle) {
        String base = StringUtils.hasText(movieTitle) ? movieTitle.trim() + " official trailer" : "movie official trailer";
        return "https://www.youtube.com/results?search_query=" + URLEncoder.encode(base, StandardCharsets.UTF_8);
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
