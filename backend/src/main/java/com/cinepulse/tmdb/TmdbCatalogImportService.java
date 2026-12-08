package com.cinepulse.tmdb;

import com.cinepulse.catalog.CastRoleType;
import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.catalog.Format;
import com.cinepulse.catalog.FormatRepository;
import com.cinepulse.catalog.Genre;
import com.cinepulse.catalog.GenreRepository;
import com.cinepulse.catalog.Language;
import com.cinepulse.catalog.LanguageRepository;
import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.MovieCast;
import com.cinepulse.catalog.MovieCastRepository;
import com.cinepulse.catalog.MovieFormat;
import com.cinepulse.catalog.MovieFormatId;
import com.cinepulse.catalog.MovieFormatRepository;
import com.cinepulse.catalog.MovieGenre;
import com.cinepulse.catalog.MovieGenreId;
import com.cinepulse.catalog.MovieGenreRepository;
import com.cinepulse.catalog.MovieLanguage;
import com.cinepulse.catalog.MovieLanguageId;
import com.cinepulse.catalog.MovieLanguageRepository;
import com.cinepulse.catalog.MovieRepository;
import com.cinepulse.common.AuditService;
import com.cinepulse.tmdb.TmdbDtos.TmdbCastDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbImportResponse;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieDetailDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieSummaryDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Imports and idempotently enriches Indian-region (IN) movies, cast photos, trailers,
 * genres, languages, and formats from TMDB without overwriting review-trigger rating columns.
 */
@Service
@Profile("!foundation-smoke")
public class TmdbCatalogImportService {

    private static final Logger log = LoggerFactory.getLogger(TmdbCatalogImportService.class);
    private static final Map<String, String> LANGUAGE_NAMES = Map.ofEntries(
            Map.entry("EN", "English"),
            Map.entry("HI", "Hindi"),
            Map.entry("MR", "Marathi"),
            Map.entry("BN", "Bengali"),
            Map.entry("PA", "Punjabi"),
            Map.entry("GU", "Gujarati"),
            Map.entry("BH", "Bhojpuri"),
            Map.entry("ML", "Malayalam"),
            Map.entry("TA", "Tamil"),
            Map.entry("TE", "Telugu"),
            Map.entry("KN", "Kannada")
    );

    private final TmdbClient tmdbClient;
    private final MovieRepository movieRepository;
    private final GenreRepository genreRepository;
    private final LanguageRepository languageRepository;
    private final FormatRepository formatRepository;
    private final MovieGenreRepository movieGenreRepository;
    private final MovieLanguageRepository movieLanguageRepository;
    private final MovieFormatRepository movieFormatRepository;
    private final MovieCastRepository movieCastRepository;
    private final CatalogCacheService catalogCacheService;
    private final AuditService auditService;
    private final boolean scheduledSyncEnabled;

    public TmdbCatalogImportService(
            TmdbClient tmdbClient,
            MovieRepository movieRepository,
            GenreRepository genreRepository,
            LanguageRepository languageRepository,
            FormatRepository formatRepository,
            MovieGenreRepository movieGenreRepository,
            MovieLanguageRepository movieLanguageRepository,
            MovieFormatRepository movieFormatRepository,
            MovieCastRepository movieCastRepository,
            CatalogCacheService catalogCacheService,
            AuditService auditService,
            @Value("${cinepulse.tmdb.scheduled-sync-enabled:true}") boolean scheduledSyncEnabled
    ) {
        this.tmdbClient = tmdbClient;
        this.movieRepository = movieRepository;
        this.genreRepository = genreRepository;
        this.languageRepository = languageRepository;
        this.formatRepository = formatRepository;
        this.movieGenreRepository = movieGenreRepository;
        this.movieLanguageRepository = movieLanguageRepository;
        this.movieFormatRepository = movieFormatRepository;
        this.movieCastRepository = movieCastRepository;
        this.catalogCacheService = catalogCacheService;
        this.auditService = auditService;
        this.scheduledSyncEnabled = scheduledSyncEnabled;
    }

    @Scheduled(cron = "${cinepulse.tmdb.sync-cron:0 0 3 * * *}")
    public void scheduledCatalogSync() {
        if (!scheduledSyncEnabled || !tmdbClient.isConfigured()) {
            log.warn("Skipping scheduled TMDB sync: TMDB credentials are not configured.");
            return;
        }
        importIndiaCatalog(null, 2);
    }

    @Transactional
    public TmdbImportResponse importIndiaCatalog(Long actorUserId, int pagesPerCategory) {
        if (!tmdbClient.isConfigured()) {
            log.warn("TMDB catalog import requested while TMDB credentials are unset; skipping.");
            return new TmdbImportResponse(
                    false,
                    0,
                    0,
                    0,
                    0,
                    "TMDB credentials are not configured; existing catalog preserved."
            );
        }

        int pages = Math.max(1, Math.min(pagesPerCategory, 3));
        Map<Long, TmdbMovieSummaryDto> uniqueByTmdbId = new LinkedHashMap<>();
        for (String category : List.of("now_playing", "upcoming", "popular")) {
            for (int page = 1; page <= pages; page++) {
                for (TmdbMovieSummaryDto summary : tmdbClient.getMoviesByCategory(category, page, "IN")) {
                    uniqueByTmdbId.putIfAbsent(summary.tmdbId(), summary);
                }
            }
        }

        int created = 0;
        int updated = 0;
        int skipped = 0;
        Instant now = Instant.now();

        for (TmdbMovieSummaryDto summary : uniqueByTmdbId.values()) {
            try {
                Optional<TmdbMovieDetailDto> detailOpt = tmdbClient.getMovieDetail(summary.tmdbId());
                if (detailOpt.isEmpty()) {
                    skipped++;
                    continue;
                }
                TmdbMovieDetailDto detail = detailOpt.get();
                Optional<Movie> existingOpt = movieRepository.findByTmdbId(detail.tmdbId())
                        .or(() -> movieRepository.findFirstByTitleIgnoreCase(detail.title()));

                Movie movie;
                boolean isNew = existingOpt.isEmpty();
                if (isNew) {
                    movie = new Movie(
                            detail.title(),
                            StringUtils.hasText(detail.overview()) ? detail.overview() : "TMDB imported title.",
                            detail.runtimeMinutes() != null ? detail.runtimeMinutes() : 120,
                            StringUtils.hasText(detail.certification()) ? detail.certification() : "UA",
                            BigDecimal.ZERO.setScale(1),
                            0,
                            parseReleaseDate(detail.releaseDate()),
                            detail.posterUrl(),
                            detail.trailerUrl(),
                            true
                    );
                } else {
                    movie = existingOpt.get();
                }

                // Never overwrite rating / votes_count maintained by fn_sync_movie_rating
                movie.enrichFromTmdb(
                        detail.tmdbId(),
                        detail.posterUrl(),
                        detail.backdropUrl(),
                        detail.trailerUrl(),
                        detail.overview(),
                        null,
                        null,
                        now
                );
                movie = movieRepository.save(movie);

                linkGenres(movie, detail.genres());
                linkLanguages(movie, detail.spokenLanguages(), detail.originalLanguage());
                linkDefaultFormats(movie);
                upsertCastIfNeeded(movie, detail.cast(), isNew);

                if (isNew) {
                    created++;
                } else {
                    updated++;
                }
            } catch (Exception ex) {
                log.warn("Failed to import TMDB movie {}: {}", summary.tmdbId(), ex.getMessage());
                skipped++;
            }
        }

        catalogCacheService.evictCatalogCachesAfterCommit();
        auditService.record(
                actorUserId,
                "TMDB_CATALOG_IMPORT",
                "MOVIE",
                null,
                Map.of("fetched", uniqueByTmdbId.size(), "created", created, "updated", updated, "skipped", skipped)
        );

        return new TmdbImportResponse(
                true,
                uniqueByTmdbId.size(),
                created,
                updated,
                skipped,
                "Imported " + created + " and updated " + updated + " movies from TMDB."
        );
    }

    private void linkGenres(Movie movie, List<String> genreNames) {
        if (genreNames == null || genreNames.isEmpty()) {
            return;
        }
        for (String rawName : genreNames) {
            String name = rawName == null ? "" : rawName.trim();
            if (name.isEmpty()) continue;
            Genre genre = genreRepository.findByNameIgnoreCase(name)
                    .orElseGet(() -> genreRepository.save(new Genre(name)));
            MovieGenreId id = new MovieGenreId(movie.getId(), genre.getId());
            if (!movieGenreRepository.existsById(id)) {
                movieGenreRepository.save(new MovieGenre(movie, genre));
            }
        }
    }

    private void linkLanguages(Movie movie, List<String> spoken, String originalLang) {
        List<String> codes = (spoken != null && !spoken.isEmpty())
                ? spoken
                : List.of(StringUtils.hasText(originalLang) ? originalLang.trim().toUpperCase(Locale.ROOT) : "EN");
        for (String rawCode : codes) {
            String code = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
            if (code.isEmpty() || code.length() > 10) continue;
            Language lang = languageRepository.findByCodeIgnoreCase(code)
                    .orElseGet(() -> languageRepository.save(
                            new Language(code, LANGUAGE_NAMES.getOrDefault(code, code))));
            MovieLanguageId id = new MovieLanguageId(movie.getId(), lang.getId());
            if (!movieLanguageRepository.existsById(id)) {
                movieLanguageRepository.save(new MovieLanguage(movie, lang));
            }
        }
    }

    private void linkDefaultFormats(Movie movie) {
        Format twoD = formatRepository.findByCodeIgnoreCase("2D")
                .orElseGet(() -> formatRepository.save(new Format("2D", "2D")));
        MovieFormatId id = new MovieFormatId(movie.getId(), twoD.getId());
        if (!movieFormatRepository.existsById(id)) {
            movieFormatRepository.save(new MovieFormat(movie, twoD));
        }
    }

    private void upsertCastIfNeeded(Movie movie, List<TmdbCastDto> castDtos, boolean isNew) {
        if (castDtos == null || castDtos.isEmpty()) {
            return;
        }
        if (!isNew && !movieCastRepository.findByMovieIdOrderByDisplayOrderAscIdAsc(movie.getId()).isEmpty()) {
            return;
        }
        for (TmdbCastDto dto : castDtos) {
            if (!StringUtils.hasText(dto.name())) continue;
            CastRoleType role = "DIRECTOR".equalsIgnoreCase(dto.roleType())
                    ? CastRoleType.DIRECTOR
                    : CastRoleType.ACTOR;
            movieCastRepository.save(new MovieCast(
                    movie,
                    dto.name().trim(),
                    role,
                    StringUtils.hasText(dto.character()) ? dto.character().trim() : null,
                    dto.order(),
                    dto.profileUrl()
            ));
        }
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
