package com.cinepulse.review;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import com.cinepulse.review.ReviewDtos.AdminReviewDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrator review moderation endpoints ({@code /api/v1/admin/reviews/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/reviews")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminReviewController {

    private final ReviewService reviewService;

    public AdminReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminReviewDto>> listAdminReviews(
            @RequestParam(name = "movieId", required = false) Long movieId,
            @RequestParam(name = "userId", required = false) Long userId,
            @RequestParam(name = "minRating", required = false) Integer minRating,
            @RequestParam(name = "maxRating", required = false) Integer maxRating,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(reviewService.listAdminReviews(
                movieId,
                userId,
                minRating,
                maxRating,
                page,
                size
        ));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteReview(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long reviewId
    ) {
        reviewService.adminDeleteReview(principal.uid(), reviewId);
        return ResponseEntity.noContent().build();
    }
}
