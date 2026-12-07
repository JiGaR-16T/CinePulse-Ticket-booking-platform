package com.cinepulse.review;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.review.ReviewDtos.AdminReviewDto;
import com.cinepulse.review.ReviewDtos.ReviewDto;
import com.cinepulse.review.ReviewDtos.ReviewRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Movie review lifecycle and moderation service. Never mutates {@code movies.rating} or
 * {@code movies.votes_count} directly; relies exclusively on PostgreSQL trigger
 * {@code trg_reviews_sync} ({@code fn_sync_movie_rating()}) and evicts catalog movie caches after commit.
 */
@Service
@Profile("!foundation-smoke")
public class ReviewService {

    private static final int MAX_PUBLIC_PAGE_SIZE = 50;
    private static final int MAX_ADMIN_PAGE_SIZE = 100;

    private static final String CHECK_ACTIVE_MOVIE_SQL = """
            SELECT id
            FROM public.movies
            WHERE id = ? AND is_active = TRUE
            """;

    private static final String PUBLIC_COUNT_SQL = """
            SELECT COUNT(*)
            FROM public.reviews r
            WHERE r.movie_id = ?
            """;

    private static final String PUBLIC_LIST_SQL = """
            SELECT r.id, r.movie_id, r.user_id, u.name AS reviewer_name,
                   r.rating, r.comment, r.created_at, r.updated_at
            FROM public.reviews r
            INNER JOIN public.users u ON u.id = r.user_id
            WHERE r.movie_id = ?
            ORDER BY r.created_at DESC, r.id DESC
            LIMIT ? OFFSET ?
            """;

    private static final String INSERT_REVIEW_SQL = """
            INSERT INTO public.reviews (user_id, movie_id, rating, comment)
            VALUES (?, ?, ?, ?)
            RETURNING id, created_at, updated_at
            """;

    private static final String SELECT_REVIEW_BY_ID_FOR_UPDATE_SQL = """
            SELECT r.id, r.user_id, r.movie_id, r.rating, r.comment, r.created_at, u.name AS reviewer_name
            FROM public.reviews r
            INNER JOIN public.users u ON u.id = r.user_id
            WHERE r.id = ?
            FOR UPDATE OF r
            """;

    private static final String UPDATE_REVIEW_SQL = """
            UPDATE public.reviews
            SET rating = ?,
                comment = ?,
                updated_at = NOW()
            WHERE id = ?
            RETURNING updated_at
            """;

    private static final String DELETE_REVIEW_SQL = """
            DELETE FROM public.reviews
            WHERE id = ?
            """;

    private static final String ADMIN_BASE_FROM = """
            FROM public.reviews r
            INNER JOIN public.movies m ON m.id = r.movie_id
            INNER JOIN public.users u ON u.id = r.user_id
            WHERE 1 = 1
            """;

    private static final String ADMIN_COUNT_SQL = "SELECT COUNT(*) " + ADMIN_BASE_FROM;

    private static final String ADMIN_SELECT_SQL = """
            SELECT r.id, r.movie_id, m.title AS movie_title, r.user_id,
                   u.name AS reviewer_name, u.email AS reviewer_email,
                   r.rating, r.comment, r.created_at, r.updated_at
            """ + ADMIN_BASE_FROM;

    private final JdbcTemplate jdbcTemplate;
    private final CatalogCacheService catalogCacheService;
    private final AuditService auditService;
    private final TransactionTemplate readOnlyTx;
    private final TransactionTemplate writeTx;

    public ReviewService(
            JdbcTemplate jdbcTemplate,
            CatalogCacheService catalogCacheService,
            AuditService auditService,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.catalogCacheService = catalogCacheService;
        this.auditService = auditService;

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);

        this.writeTx = new TransactionTemplate(transactionManager);
        this.writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public PageResponse<ReviewDto> listMovieReviews(long movieId, Long callerUserId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PUBLIC_PAGE_SIZE) {
            throw new BadRequestException(
                    "INVALID_PAGINATION",
                    "page must be >= 0 and size must be between 1 and " + MAX_PUBLIC_PAGE_SIZE
            );
        }

        return readOnlyTx.execute(txStatus -> {
            requireActiveMovie(movieId);

            Long total = jdbcTemplate.queryForObject(PUBLIC_COUNT_SQL, Long.class, movieId);
            long totalElements = total == null ? 0L : total;
            if (totalElements == 0) {
                return new PageResponse<>(List.of(), page, size, 0L, 0, true);
            }

            List<ReviewDto> content = jdbcTemplate.query(
                    PUBLIC_LIST_SQL,
                    (rs, rowNum) -> {
                        long authorId = rs.getLong("user_id");
                        return new ReviewDto(
                                rs.getLong("id"),
                                rs.getLong("movie_id"),
                                rs.getString("reviewer_name"),
                                rs.getInt("rating"),
                                rs.getString("comment"),
                                rs.getTimestamp("created_at").toInstant(),
                                rs.getTimestamp("updated_at").toInstant(),
                                callerUserId != null && callerUserId.equals(authorId)
                        );
                    },
                    movieId,
                    size,
                    (long) page * size
            );

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(content, page, size, totalElements, totalPages, isLast);
        });
    }

    public ReviewDto createReview(long userId, long movieId, ReviewRequest request) {
        String cleanComment = normalizeComment(request.comment());
        short ratingVal = request.rating().shortValue();

        return writeTx.execute(txStatus -> {
            requireActiveMovie(movieId);

            String authorName = jdbcTemplate.queryForObject(
                    "SELECT name FROM public.users WHERE id = ?",
                    String.class,
                    userId
            );

            try {
                Map<String, Object> inserted = jdbcTemplate.queryForMap(
                        INSERT_REVIEW_SQL,
                        new Object[]{userId, movieId, ratingVal, cleanComment},
                        new int[]{Types.BIGINT, Types.BIGINT, Types.SMALLINT, Types.VARCHAR}
                );
                catalogCacheService.evictCatalogCachesAfterCommit();
                return new ReviewDto(
                        ((Number) inserted.get("id")).longValue(),
                        movieId,
                        authorName,
                        ratingVal,
                        cleanComment,
                        ((java.sql.Timestamp) inserted.get("created_at")).toInstant(),
                        ((java.sql.Timestamp) inserted.get("updated_at")).toInstant(),
                        true
                );
            } catch (DataIntegrityViolationException ex) {
                throw new ConflictException(
                        "REVIEW_ALREADY_EXISTS",
                        "You have already submitted a review for this movie"
                );
            }
        });
    }

    public ReviewDto updateReview(long userId, long movieId, long reviewId, ReviewRequest request) {
        String cleanComment = normalizeComment(request.comment());
        short ratingVal = request.rating().shortValue();

        return writeTx.execute(txStatus -> {
            Map<String, Object> row = lockReviewForMovieOrThrow(reviewId, movieId);
            long authorId = ((Number) row.get("user_id")).longValue();
            if (authorId != userId) {
                throw new ForbiddenException("REVIEW_FORBIDDEN", "You can only edit your own review");
            }

            java.sql.Timestamp updatedAt = jdbcTemplate.queryForObject(
                    UPDATE_REVIEW_SQL,
                    java.sql.Timestamp.class,
                    ratingVal,
                    cleanComment,
                    reviewId
            );
            catalogCacheService.evictCatalogCachesAfterCommit();
            return new ReviewDto(
                    reviewId,
                    movieId,
                    (String) row.get("reviewer_name"),
                    ratingVal,
                    cleanComment,
                    ((java.sql.Timestamp) row.get("created_at")).toInstant(),
                    updatedAt.toInstant(),
                    true
            );
        });
    }

    public void deleteOwnReview(long userId, long movieId, long reviewId) {
        writeTx.executeWithoutResult(txStatus -> {
            Map<String, Object> row = lockReviewForMovieOrThrow(reviewId, movieId);
            long authorId = ((Number) row.get("user_id")).longValue();
            if (authorId != userId) {
                throw new ForbiddenException("REVIEW_FORBIDDEN", "You can only delete your own review");
            }
            jdbcTemplate.update(DELETE_REVIEW_SQL, reviewId);
            catalogCacheService.evictCatalogCachesAfterCommit();
        });
    }

    public PageResponse<AdminReviewDto> listAdminReviews(
            Long movieId,
            Long userId,
            Integer minRating,
            Integer maxRating,
            int page,
            int size
    ) {
        if (page < 0 || size < 1 || size > MAX_ADMIN_PAGE_SIZE) {
            throw new BadRequestException(
                    "INVALID_PAGINATION",
                    "page must be >= 0 and size must be between 1 and " + MAX_ADMIN_PAGE_SIZE
            );
        }
        if ((minRating != null && (minRating < 1 || minRating > 10))
                || (maxRating != null && (maxRating < 1 || maxRating > 10))) {
            throw new BadRequestException("INVALID_RATING_FILTER", "minRating and maxRating must be between 1 and 10");
        }
        if (minRating != null && maxRating != null && minRating > maxRating) {
            throw new BadRequestException("INVALID_RATING_RANGE", "minRating cannot exceed maxRating");
        }

        return readOnlyTx.execute(txStatus -> {
            StringBuilder whereClause = new StringBuilder();
            List<Object> params = new ArrayList<>();
            if (movieId != null) {
                whereClause.append(" AND r.movie_id = ?");
                params.add(movieId);
            }
            if (userId != null) {
                whereClause.append(" AND r.user_id = ?");
                params.add(userId);
            }
            if (minRating != null) {
                whereClause.append(" AND r.rating >= ?");
                params.add(minRating);
            }
            if (maxRating != null) {
                whereClause.append(" AND r.rating <= ?");
                params.add(maxRating);
            }

            Long total = jdbcTemplate.queryForObject(
                    ADMIN_COUNT_SQL + whereClause,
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

            List<AdminReviewDto> content = jdbcTemplate.query(
                    ADMIN_SELECT_SQL + whereClause + " ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?",
                    (rs, rowNum) -> new AdminReviewDto(
                            rs.getLong("id"),
                            rs.getLong("movie_id"),
                            rs.getString("movie_title"),
                            rs.getLong("user_id"),
                            rs.getString("reviewer_name"),
                            rs.getString("reviewer_email"),
                            rs.getInt("rating"),
                            rs.getString("comment"),
                            rs.getTimestamp("created_at").toInstant(),
                            rs.getTimestamp("updated_at").toInstant()
                    ),
                    pageParams.toArray()
            );

            int totalPages = (int) Math.ceil((double) totalElements / size);
            boolean isLast = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(content, page, size, totalElements, totalPages, isLast);
        });
    }

    public void adminDeleteReview(long adminUserId, long reviewId) {
        writeTx.executeWithoutResult(txStatus -> {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(SELECT_REVIEW_BY_ID_FOR_UPDATE_SQL, reviewId);
            if (rows.isEmpty()) {
                throw new NotFoundException("REVIEW_NOT_FOUND", "Review not found");
            }
            Map<String, Object> row = rows.getFirst();
            long movieId = ((Number) row.get("movie_id")).longValue();
            long authorId = ((Number) row.get("user_id")).longValue();
            int rating = ((Number) row.get("rating")).intValue();

            jdbcTemplate.update(DELETE_REVIEW_SQL, reviewId);

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("movieId", movieId);
            details.put("reviewAuthorUserId", authorId);
            details.put("rating", rating);
            auditService.record(adminUserId, "ADMIN_REVIEW_DELETE", "REVIEW", reviewId, details);

            catalogCacheService.evictCatalogCachesAfterCommit();
        });
    }

    private void requireActiveMovie(long movieId) {
        List<Long> ids = jdbcTemplate.queryForList(CHECK_ACTIVE_MOVIE_SQL, Long.class, movieId);
        if (ids.isEmpty()) {
            throw new NotFoundException("MOVIE_NOT_FOUND", "Movie not found");
        }
    }

    private Map<String, Object> lockReviewForMovieOrThrow(long reviewId, long movieId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(SELECT_REVIEW_BY_ID_FOR_UPDATE_SQL, reviewId);
        if (rows.isEmpty()) {
            throw new NotFoundException("REVIEW_NOT_FOUND", "Review not found");
        }
        Map<String, Object> row = rows.getFirst();
        long linkedMovieId = ((Number) row.get("movie_id")).longValue();
        if (linkedMovieId != movieId) {
            throw new NotFoundException("REVIEW_NOT_FOUND", "Review not found for this movie");
        }
        return row;
    }

    private static String normalizeComment(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
