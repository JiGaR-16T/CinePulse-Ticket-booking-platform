package com.cinepulse.common;

import java.util.List;

/**
 * Standard CinePulse pagination response envelope matching spec Section 7.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean last
) {
}
