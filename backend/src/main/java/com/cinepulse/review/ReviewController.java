package com.cinepulse.review;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import com.cinepulse.review.ReviewDtos.ReviewDto;
import com.cinepulse.review.ReviewDtos.ReviewRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Movie review endpoints ({@code /api/v1/movies/{id}/reviews/**}).
 * {@code GET} is public (populating {@code mine=true} when a valid Bearer principal is present);
 * {@code POST}, {@code PUT}, and {@code DELETE} require authentication.
 */
@RestController
@RequestMapping("/api/v1/movies/{id}/reviews")
@Profile("!foundation-smoke")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<ReviewDto>> listMovieReviews(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long movieId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "5") int size
    ) {
        Long callerUid = principal == null ? null : principal.uid();
        return ResponseEntity.ok(reviewService.listMovieReviews(movieId, callerUid, page, size));
    }

    @PostMapping
    public ResponseEntity<ReviewDto> createReview(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long movieId,
            @Valid @RequestBody ReviewRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reviewService.createReview(principal.uid(), movieId, request));
    }

    @PutMapping("/{reviewId}")
    public ResponseEntity<ReviewDto> updateReview(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long movieId,
            @PathVariable("reviewId") long reviewId,
            @Valid @RequestBody ReviewRequest request
    ) {
        return ResponseEntity.ok(reviewService.updateReview(principal.uid(), movieId, reviewId, request));
    }

    @DeleteMapping("/{reviewId}")
    public ResponseEntity<Void> deleteOwnReview(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long movieId,
            @PathVariable("reviewId") long reviewId
    ) {
        reviewService.deleteOwnReview(principal.uid(), movieId, reviewId);
        return ResponseEntity.noContent().build();
    }
}
