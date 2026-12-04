package com.cinepulse.common;

/**
 * Verified server-side authenticated principal populated exclusively from DB-validated
 * {@code authz_version} state and Spring Security authorities (never from client bodies).
 */
public record AuthenticatedUser(
        Long uid,
        String role
) {
}
