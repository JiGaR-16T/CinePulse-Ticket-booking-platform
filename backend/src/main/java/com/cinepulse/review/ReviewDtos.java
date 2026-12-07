package com.cinepulse.review;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Request and response DTOs for customer and admin movie review endpoints.
 * Unknown properties (including {@code movieId} in body) are rejected via global
 * {@code FAIL_ON_UNKNOWN_PROPERTIES}.
 */
public final class ReviewDtos {

    private ReviewDtos() {
    }

    public record ReviewRequest(
            @NotNull(message = "rating is required")
            @Min(value = 1, message = "rating must be between 1 and 10")
            @Max(value = 10, message = "rating must be between 1 and 10")
            Integer rating,

            @Size(max = 1000, message = "comment must not exceed 1000 characters")
            String comment
    ) {
    }

    public record ReviewDto(
            long id,
            long movieId,
            String reviewerName,
            int rating,
            String comment,
            Instant createdAt,
            Instant updatedAt,
            boolean mine
    ) {
    }

    public record AdminReviewDto(
            long id,
            long movieId,
            String movieTitle,
            long userId,
            String reviewerName,
            String reviewerEmail,
            int rating,
            String comment,
            Instant createdAt,
            Instant updatedAt
    ) {
    }
}
