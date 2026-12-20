package com.cinepulse.tmdb;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.MovieCatalogChangedEvent;
import com.cinepulse.catalog.MovieRepository;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieDetailDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieSummaryDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbSyncRequest;
import com.cinepulse.tmdb.TmdbDtos.TmdbSyncResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Admin sync service that enriches existing movies or imports TMDB entries without deleting
 * any existing movies referenced by shows or bookings.
 */
@Service
@Profile("!foundation-smoke")
public class TmdbSyncService {

    private final TmdbClient tmdbClient;
    private final MovieRepository movieRepository;
    private final CatalogCacheService catalogCacheService;
    private final AuditService auditService;
    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    public TmdbSyncService(
            TmdbClient tmdbClient,
            MovieRepository movieRepository,
            CatalogCacheService catalogCacheService,
            AuditService auditService
    ) {
        this.tmdbClient = tmdbClient;
        this.movieRepository = movieRepository;
        this.catalogCacheService = catalogCacheService;
        this.auditService = auditService;
    }

    @Transactional
    public TmdbSyncResponse syncMovies(Long actorUserId, TmdbSyncRequest request) {
        if (!tmdbClient.isConfigured()) {
            return new TmdbSyncResponse(
                    false,
                    0,
                    0,
                    0,
                    "TMDB credentials are not configured; existing catalog preserved.",
                    List.of()
            );
        }

        Instant now = Instant.now();
        List<Long> affectedIds = new ArrayList<>();
        int enriched = 0;
        int created = 0;

        if (request != null && request.tmdbId() != null) {
            TmdbMovieDetailDto detail = tmdbClient.getMovieDetail(request.tmdbId())
                    .orElseThrow(() -> new NotFoundException("TMDB_MOVIE_NOT_FOUND", "TMDB movie not found"));
            Movie saved = upsertFromDetail(detail, request.targetMovieId(), now);
            affectedIds.add(saved.getId());
            if (request.targetMovieId() != null || saved.getMetadataUpdatedAt() != null) {
                enriched++;
            } else {
                created++;
            }
        } else {
            String category = request != null && StringUtils.hasText(request.category())
                    ? request.category()
                    : "now_playing";
            int limit = request != null && request.limit() != null
                    ? Math.max(1, Math.min(request.limit(), 20))
                    : 10;

            List<TmdbMovieSummaryDto> summaries = tmdbClient.getMoviesByCategory(category, 1, "IN");
            int count = 0;
            for (TmdbMovieSummaryDto summary : summaries) {
                if (count >= limit) {
                    break;
                }
                Optional<Movie> existing = movieRepository.findByTmdbId(summary.tmdbId())
                        .or(() -> movieRepository.findFirstByTitleIgnoreCase(summary.title()));
                Optional<TmdbMovieDetailDto> detailOpt = tmdbClient.getMovieDetail(summary.tmdbId());
                if (existing.isPresent()) {
                    Movie movie = existing.get();
                    applyEnrichment(movie, summary, detailOpt.orElse(null), now);
                    movieRepository.save(movie);
                    affectedIds.add(movie.getId());
                    enriched++;
                } else {
                    Movie createdMovie = createMovieFromTmdb(summary, detailOpt.orElse(null), now);
                    movieRepository.save(createdMovie);
                    affectedIds.add(createdMovie.getId());
                    created++;
                }
                count++;
            }
        }

        catalogCacheService.evictCatalogCachesAfterCommit();
        if (eventPublisher != null) {
            for (Long movieId : affectedIds) {
                eventPublisher.publishEvent(new MovieCatalogChangedEvent(movieId, actorUserId));
            }
        }
        auditService.record(
                actorUserId,
                "TMDB_SYNC_CATALOG",
                "MOVIE",
                affectedIds.isEmpty() ? null : affectedIds.getFirst(),
                Map.of("enriched", enriched, "created", created)
        );

        return new TmdbSyncResponse(
                true,
                affectedIds.size(),
                enriched,
                created,
                "Synchronized " + affectedIds.size() + " movie(s) from TMDB.",
                affectedIds
        );
    }

    private Movie upsertFromDetail(TmdbMovieDetailDto detail, Long targetMovieId, Instant now) {
        Movie movie = targetMovieId != null
                ? movieRepository.findById(targetMovieId)
                        .orElseThrow(() -> new NotFoundException("MOVIE_NOT_FOUND", "Target movie not found"))
                : movieRepository.findByTmdbId(detail.tmdbId())
                        .or(() -> movieRepository.findFirstByTitleIgnoreCase(detail.title()))
                        .orElseGet(() -> new Movie(
                                detail.title(),
                                detail.overview(),
                                detail.runtimeMinutes() != null ? detail.runtimeMinutes() : 120,
                                "UA",
                                BigDecimal.valueOf(detail.voteAverage()).setScale(1, RoundingMode.HALF_UP),
                                detail.voteCount(),
                                parseReleaseDate(detail.releaseDate()),
                                detail.posterUrl(),
                                detail.trailerUrl(),
                                true
                        ));

        movie.enrichFromTmdb(
                detail.tmdbId(),
                detail.posterUrl(),
                detail.backdropUrl(),
                detail.trailerUrl(),
                detail.overview(),
                BigDecimal.valueOf(detail.voteAverage()).setScale(1, RoundingMode.HALF_UP),
                detail.voteCount(),
                now
        );
        return movieRepository.save(movie);
    }

    private void applyEnrichment(Movie movie, TmdbMovieSummaryDto summary, TmdbMovieDetailDto detail, Instant now) {
        String poster = detail != null && detail.posterUrl() != null ? detail.posterUrl() : summary.posterUrl();
        String backdrop = detail != null && detail.backdropUrl() != null ? detail.backdropUrl() : summary.backdropUrl();
        String trailer = detail != null ? detail.trailerUrl() : null;
        String overview = detail != null && StringUtils.hasText(detail.overview()) ? detail.overview() : summary.overview();
        double voteAvg = detail != null ? detail.voteAverage() : summary.voteAverage();
        int voteCnt = detail != null ? detail.voteCount() : summary.voteCount();

        movie.enrichFromTmdb(
                summary.tmdbId(),
                poster,
                backdrop,
                trailer,
                overview,
                BigDecimal.valueOf(voteAvg).setScale(1, RoundingMode.HALF_UP),
                voteCnt,
                now
        );
    }

    private Movie createMovieFromTmdb(TmdbMovieSummaryDto summary, TmdbMovieDetailDto detail, Instant now) {
        int runtime = detail != null && detail.runtimeMinutes() != null ? detail.runtimeMinutes() : 120;
        String trailer = detail != null ? detail.trailerUrl() : null;
        Movie movie = new Movie(
                summary.title(),
                StringUtils.hasText(summary.overview()) ? summary.overview() : "TMDB imported title.",
                runtime,
                "UA",
                BigDecimal.valueOf(summary.voteAverage()).setScale(1, RoundingMode.HALF_UP),
                summary.voteCount(),
                parseReleaseDate(summary.releaseDate()),
                summary.posterUrl(),
                trailer,
                true
        );
        applyEnrichment(movie, summary, detail, now);
        return movie;
    }

    private static LocalDate parseReleaseDate(String raw) {
        if (!StringUtils.hasText(raw)) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (Exception ex) {
            return LocalDate.now();
        }
    }
}
