package com.cinepulse.tmdb;

import java.util.List;

/**
 * Immutable DTOs for the server-side TMDB proxy and admin sync endpoints.
 */
public final class TmdbDtos {

    private TmdbDtos() {
    }

    public record TmdbStatusDto(
            boolean configured,
            String imageBaseUrl,
            String mode
    ) {
    }

    public record TmdbMovieSummaryDto(
            long tmdbId,
            String title,
            String overview,
            String posterPath,
            String posterUrl,
            String backdropPath,
            String backdropUrl,
            String releaseDate,
            double voteAverage,
            int voteCount,
            String originalLanguage,
            List<Integer> genreIds
    ) {
    }

    public record TmdbCastDto(
            long id,
            String name,
            String character,
            String profileUrl,
            int order,
            String roleType
    ) {
    }

    public record TmdbMovieDetailDto(
            long tmdbId,
            String title,
            String tagline,
            String overview,
            String posterUrl,
            String backdropUrl,
            String trailerUrl,
            String releaseDate,
            Integer runtimeMinutes,
            double voteAverage,
            int voteCount,
            String originalLanguage,
            String certification,
            List<String> genres,
            List<String> spokenLanguages,
            List<TmdbCastDto> cast
    ) {
    }

    public record TmdbImportResponse(
            boolean configured,
            int fetched,
            int created,
            int updated,
            int skipped,
            String message
    ) {
    }

    public record TmdbSyncRequest(
            Long tmdbId,
            Long targetMovieId,
            String category,
            Integer limit
    ) {
    }

    public record TmdbSyncResponse(
            boolean configured,
            int processed,
            int enriched,
            int created,
            String message,
            List<Long> affectedMovieIds
    ) {
    }
}
