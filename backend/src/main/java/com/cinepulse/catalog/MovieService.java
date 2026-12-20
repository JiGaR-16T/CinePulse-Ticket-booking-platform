package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.AdminMovieDto;
import com.cinepulse.catalog.CatalogDtos.AdminMovieRequest;
import com.cinepulse.catalog.CatalogDtos.DerivedMovieStatus;
import com.cinepulse.catalog.CatalogDtos.FormatDto;
import com.cinepulse.catalog.CatalogDtos.GenreDto;
import com.cinepulse.catalog.CatalogDtos.LanguageDto;
import com.cinepulse.catalog.CatalogDtos.MovieCardDto;
import com.cinepulse.catalog.CatalogDtos.MovieCastDto;
import com.cinepulse.catalog.CatalogDtos.MovieCastRequest;
import com.cinepulse.catalog.CatalogDtos.MovieDetailDto;
import com.cinepulse.catalog.CatalogDtos.MovieSortOption;
import com.cinepulse.catalog.CatalogDtos.MovieStatusFilter;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.config.AppProperties;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Profile("!foundation-smoke")
public class MovieService {

    private static final BigDecimal ZERO_RATING = new BigDecimal("0.0");
    private static final BigDecimal MAX_RATING = new BigDecimal("10.0");

    private final EntityManager entityManager;
    private final MovieRepository movieRepository;
    private final GenreRepository genreRepository;
    private final LanguageRepository languageRepository;
    private final FormatRepository formatRepository;
    private final MovieGenreRepository movieGenreRepository;
    private final MovieLanguageRepository movieLanguageRepository;
    private final MovieFormatRepository movieFormatRepository;
    private final MovieCastRepository movieCastRepository;
    private final CatalogCacheService cacheService;
    private final AuditService auditService;
    private final AppProperties appProperties;
    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    public MovieService(
            EntityManager entityManager,
            MovieRepository movieRepository,
            GenreRepository genreRepository,
            LanguageRepository languageRepository,
            FormatRepository formatRepository,
            MovieGenreRepository movieGenreRepository,
            MovieLanguageRepository movieLanguageRepository,
            MovieFormatRepository movieFormatRepository,
            MovieCastRepository movieCastRepository,
            CatalogCacheService cacheService,
            AuditService auditService,
            AppProperties appProperties) {
        this.entityManager = entityManager;
        this.movieRepository = movieRepository;
        this.genreRepository = genreRepository;
        this.languageRepository = languageRepository;
        this.formatRepository = formatRepository;
        this.movieGenreRepository = movieGenreRepository;
        this.movieLanguageRepository = movieLanguageRepository;
        this.movieFormatRepository = movieFormatRepository;
        this.movieCastRepository = movieCastRepository;
        this.cacheService = cacheService;
        this.auditService = auditService;
        this.appProperties = appProperties;
    }

    @Transactional(readOnly = true)
    public PageResponse<MovieCardDto> filterMovies(
            Long cityId,
            String statusParam,
            Long genreId,
            Long languageId,
            Long formatId,
            String title,
            BigDecimal minRating,
            String sortParam,
            int page,
            int size) {
        CatalogValidation.validatePagination(page, size, CatalogValidation.MAX_MOVIE_FILTER_PAGE_SIZE);
        validatePositiveOptionalId(cityId, "cityId");
        validatePositiveOptionalId(genreId, "genreId");
        validatePositiveOptionalId(languageId, "languageId");
        validatePositiveOptionalId(formatId, "formatId");

        if (minRating != null && (minRating.compareTo(ZERO_RATING) < 0 || minRating.compareTo(MAX_RATING) > 0)) {
            throw new BadRequestException("INVALID_MIN_RATING", "minRating must be between 0 and 10");
        }

        boolean hasTitle = StringUtils.hasText(title);
        MovieStatusFilter statusFilter = parseStatusFilter(statusParam, hasTitle);
        MovieSortOption sortOption = parseSortOption(sortParam);

        boolean defaultCacheEligible = cityId != null
                && statusFilter == MovieStatusFilter.NOW_SHOWING
                && genreId == null
                && languageId == null
                && formatId == null
                && !hasTitle
                && minRating == null
                && sortOption == MovieSortOption.POPULARITY
                && size == 12;

        if (defaultCacheEligible) {
            return cacheService.getOrLoadDefaultMoviesPage(
                    cityId,
                    page,
                    () -> executeMovieFilterQuery(
                            cityId, statusFilter, null, null, null, null, null, sortOption, page, size));
        }

        return executeMovieFilterQuery(
                cityId,
                statusFilter,
                genreId,
                languageId,
                formatId,
                CatalogValidation.toIlikePattern(title),
                minRating,
                sortOption,
                page,
                size);
    }

    @Transactional(readOnly = true)
    public MovieDetailDto getMovieDetail(long movieId, Long cityId) {
        validatePositiveOptionalId(cityId, "cityId");

        String cityScopeClause = cityId != null ? "AND t.city_id = :cityId" : "";
        String tzCte = cityId != null
                ? """
                        SELECT COALESCE(
                          (SELECT t.timezone FROM public.theaters t
                           WHERE t.city_id = :cityId AND t.is_active = TRUE
                           ORDER BY t.id ASC LIMIT 1),
                          'Asia/Kolkata'
                        ) AS tz
                        """
                : "SELECT 'Asia/Kolkata'::varchar AS tz";

        String sql = """
                WITH city_tz AS (
                  %s
                )
                SELECT
                  m.id, m.title, m.description, m.poster_url, m.trailer_url, m.certification,
                  m.duration_minutes, m.rating, m.votes_count, m.release_date,
                  CASE
                    WHEN m.release_date > (NOW() AT TIME ZONE (SELECT tz FROM city_tz))::date
                      THEN 'COMING_SOON'
                    WHEN EXISTS (
                      SELECT 1
                      FROM public.shows sh
                      INNER JOIN public.screens sc ON sc.id = sh.screen_id
                      INNER JOIN public.theaters t ON t.id = sc.theater_id
                      WHERE sh.movie_id = m.id
                        AND sh.status = 'SCHEDULED'
                        AND sh.start_at > NOW()
                        AND (sh.start_at AT TIME ZONE t.timezone)::date <= ((NOW() AT TIME ZONE t.timezone)::date + :windowEndOffset)
                        AND t.is_active = TRUE
                        %s
                    ) THEN 'NOW_SHOWING'
                    ELSE 'NO_UPCOMING_SHOWS'
                  END AS derived_status,
                  m.backdrop_url, m.tmdb_id, m.metadata_source
                FROM public.movies m
                WHERE m.id = :movieId AND m.is_active = TRUE
                """.formatted(tzCte, cityScopeClause);

        Query query = entityManager.createNativeQuery(sql);
        query.setParameter("movieId", movieId);
        query.setParameter("windowEndOffset", advanceWindowEndOffset());
        if (cityId != null) {
            query.setParameter("cityId", cityId);
        }

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        if (rows.isEmpty()) {
            throw new NotFoundException("MOVIE_NOT_FOUND", "Movie not found");
        }

        Object[] row = rows.getFirst();
        List<Long> ids = List.of(movieId);
        Map<Long, List<String>> languagesByMovie = loadLanguageNames(ids);
        Map<Long, List<String>> formatsByMovie = loadFormatCodes(ids);
        Map<Long, List<String>> genresByMovie = loadGenreNames(ids);
        List<MovieCastDto> cast = movieCastRepository.findByMovieIdOrderByDisplayOrderAscIdAsc(movieId).stream()
                .map(MovieService::toCastDto)
                .toList();

        String title = (String) row[1];
        String normalizedTrailer = CatalogValidation.normalizeYoutubeWatchUrl((String) row[4]);
        String trailerSearchUrl = CatalogValidation.buildYoutubeSearchUrl(title);

        return new MovieDetailDto(
                ((Number) row[0]).longValue(),
                title,
                (String) row[2],
                (String) row[3],
                normalizedTrailer,
                (String) row[5],
                ((Number) row[6]).intValue(),
                toBigDecimal(row[7]),
                ((Number) row[8]).intValue(),
                toLocalDate(row[9]),
                DerivedMovieStatus.valueOf((String) row[10]),
                languagesByMovie.getOrDefault(movieId, List.of()),
                formatsByMovie.getOrDefault(movieId, List.of()),
                genresByMovie.getOrDefault(movieId, List.of()),
                cast,
                (String) row[11],
                row[12] != null ? ((Number) row[12]).longValue() : null,
                (String) row[13],
                normalizedTrailer,
                trailerSearchUrl);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminMovieDto> listAdminMovies(String search, int page, int size) {
        CatalogValidation.validatePagination(page, size);
        Sort sort = Sort.by(Sort.Order.desc("id"));
        String pattern = CatalogValidation.toLowerLikePattern(search);
        Page<Movie> result = movieRepository.searchAdmin(pattern, PageRequest.of(page, size, sort));
        List<Movie> movies = result.getContent();
        if (movies.isEmpty()) {
            return new PageResponse<>(List.of(), page, size, result.getTotalElements(), result.getTotalPages(),
                    result.isLast());
        }

        List<Long> movieIds = movies.stream().map(Movie::getId).toList();
        Map<Long, List<GenreDto>> genresMap = loadAdminGenres(movieIds);
        Map<Long, List<LanguageDto>> languagesMap = loadAdminLanguages(movieIds);
        Map<Long, List<FormatDto>> formatsMap = loadAdminFormats(movieIds);
        Map<Long, List<MovieCastDto>> castMap = loadCastByMovieIds(movieIds);

        List<AdminMovieDto> content = movies.stream()
                .map(m -> toAdminDto(
                        m,
                        genresMap.getOrDefault(m.getId(), List.of()),
                        languagesMap.getOrDefault(m.getId(), List.of()),
                        formatsMap.getOrDefault(m.getId(), List.of()),
                        castMap.getOrDefault(m.getId(), List.of())))
                .toList();
        return new PageResponse<>(content, page, size, result.getTotalElements(), result.getTotalPages(),
                result.isLast());
    }

    @Transactional(readOnly = true)
    public AdminMovieDto getAdminMovie(long id) {
        Movie movie = requireMovie(id);
        List<Long> ids = List.of(id);
        return toAdminDto(
                movie,
                loadAdminGenres(ids).getOrDefault(id, List.of()),
                loadAdminLanguages(ids).getOrDefault(id, List.of()),
                loadAdminFormats(ids).getOrDefault(id, List.of()),
                loadCastByMovieIds(ids).getOrDefault(id, List.of()));
    }

    @Transactional
    public AdminMovieDto createMovie(long actorId, AdminMovieRequest req) {
        ValidatedLookups lookups = validateLookupsAndUrls(req);
        Movie movie = new Movie(
                req.title(),
                req.description(),
                req.durationMinutes(),
                StringUtils.hasText(req.certification()) ? req.certification() : "UA",
                new BigDecimal("0.0"),
                0,
                req.releaseDate(),
                lookups.posterUrl(),
                lookups.trailerUrl(),
                req.isActive() == null || req.isActive());
        Movie saved = movieRepository.saveAndFlush(movie);
        saveAssociations(saved, lookups.genres(), lookups.languages(), lookups.formats(), req.cast());
        auditService.record(
                actorId,
                "ADMIN_MOVIE_CREATE",
                "movies",
                saved.getId(),
                Map.of("title", saved.getTitle(), "isActive", saved.isActive()));
        cacheService.evictCatalogCachesAfterCommit();
        if (saved.isActive() && eventPublisher != null) {
            eventPublisher.publishEvent(new MovieCatalogChangedEvent(saved.getId(), actorId));
        }
        return getAdminMovie(saved.getId());
    }

    @Transactional
    public AdminMovieDto updateMovie(long actorId, long id, AdminMovieRequest req) {
        Movie movie = requireMovie(id);
        ValidatedLookups lookups = validateLookupsAndUrls(req);
        movie.updateMetadata(
                req.title(),
                req.description(),
                req.durationMinutes(),
                StringUtils.hasText(req.certification()) ? req.certification() : "UA",
                req.releaseDate(),
                lookups.posterUrl(),
                lookups.trailerUrl(),
                req.isActive() == null || req.isActive());
        movieRepository.flush();

        movieGenreRepository.deleteByMovieId(id);
        movieLanguageRepository.deleteByMovieId(id);
        movieFormatRepository.deleteByMovieId(id);
        movieCastRepository.deleteByMovieId(id);
        entityManager.flush();

        saveAssociations(movie, lookups.genres(), lookups.languages(), lookups.formats(), req.cast());
        auditService.record(
                actorId,
                "ADMIN_MOVIE_UPDATE",
                "movies",
                movie.getId(),
                Map.of("title", movie.getTitle(), "isActive", movie.isActive()));
        cacheService.evictCatalogCachesAfterCommit();
        if (movie.isActive() && eventPublisher != null) {
            eventPublisher.publishEvent(new MovieCatalogChangedEvent(movie.getId(), actorId));
        }
        return getAdminMovie(movie.getId());
    }

    @Transactional
    public void deleteMovie(long actorId, long id) {
        Movie movie = requireMovie(id);
        movieRepository.delete(movie);
        movieRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_MOVIE_DELETE",
                "movies",
                id,
                Map.of("title", movie.getTitle()));
        cacheService.evictCatalogCachesAfterCommit();
    }

    private PageResponse<MovieCardDto> executeMovieFilterQuery(
            Long cityId,
            MovieStatusFilter statusFilter,
            Long genreId,
            Long languageId,
            Long formatId,
            String titlePattern,
            BigDecimal minRating,
            MovieSortOption sortOption,
            int page,
            int size) {
        StringBuilder predicates = new StringBuilder();
        if (genreId != null) {
            predicates.append(
                    " AND EXISTS (SELECT 1 FROM public.movie_genres mg WHERE mg.movie_id = m.id AND mg.genre_id = :genreId)");
        }
        if (languageId != null) {
            predicates.append(
                    " AND EXISTS (SELECT 1 FROM public.movie_languages ml WHERE ml.movie_id = m.id AND ml.language_id = :languageId)");
        }
        if (formatId != null) {
            predicates.append(
                    " AND EXISTS (SELECT 1 FROM public.movie_formats mf WHERE mf.movie_id = m.id AND mf.format_id = :formatId)");
        }
        if (titlePattern != null) {
            predicates.append(" AND m.title ILIKE :titlePattern ESCAPE '\\'");
        }
        if (minRating != null) {
            predicates.append(" AND m.rating >= :minRating");
        }

        String cityScopeClause = cityId != null ? "AND t.city_id = :cityId" : "";
        String tzCte = cityId != null
                ? """
                        SELECT COALESCE(
                          (SELECT t.timezone FROM public.theaters t
                           WHERE t.city_id = :cityId AND t.is_active = TRUE
                           ORDER BY t.id ASC LIMIT 1),
                          'Asia/Kolkata'
                        ) AS tz
                        """
                : "SELECT 'Asia/Kolkata'::varchar AS tz";

        String statusWhere = statusFilter == MovieStatusFilter.ALL
                ? ""
                : "WHERE derived_status = :derivedStatus";

        String orderBy = switch (sortOption) {
            case POPULARITY -> "ORDER BY votes_count DESC, rating DESC, id ASC";
            case RATING_DESC -> "ORDER BY rating DESC, votes_count DESC, id ASC";
            case RELEASE_DESC -> "ORDER BY release_date DESC, votes_count DESC, id ASC";
        };

        String baseCte = """
                WITH city_tz AS (
                  %s
                ),
                candidates AS (
                  SELECT
                    m.id, m.title, m.poster_url, m.certification, m.duration_minutes,
                    m.rating, m.votes_count, m.release_date,
                    CASE
                      WHEN m.release_date > (NOW() AT TIME ZONE (SELECT tz FROM city_tz))::date
                        THEN 'COMING_SOON'
                      WHEN EXISTS (
                        SELECT 1
                        FROM public.shows sh
                        INNER JOIN public.screens sc ON sc.id = sh.screen_id
                        INNER JOIN public.theaters t ON t.id = sc.theater_id
                        WHERE sh.movie_id = m.id
                          AND sh.status = 'SCHEDULED'
                          AND sh.start_at > NOW()
                          AND (sh.start_at AT TIME ZONE t.timezone)::date <= ((NOW() AT TIME ZONE t.timezone)::date + :windowEndOffset)
                          AND t.is_active = TRUE
                          %s
                      ) THEN 'NOW_SHOWING'
                      ELSE 'NO_UPCOMING_SHOWS'
                    END AS derived_status,
                    m.backdrop_url, m.tmdb_id, m.metadata_source, m.trailer_url, m.description
                  FROM public.movies m
                  WHERE m.is_active = TRUE
                    %s
                )
                """.formatted(tzCte, cityScopeClause, predicates);

        String pageSql = baseCte + """
                SELECT id, title, poster_url, certification, duration_minutes, rating, votes_count,
                       release_date, derived_status, backdrop_url, tmdb_id, metadata_source, trailer_url,
                       description, COUNT(*) OVER() AS total_count
                FROM candidates
                %s
                %s
                LIMIT :limit OFFSET :offset
                """.formatted(statusWhere, orderBy);

        Query query = entityManager.createNativeQuery(pageSql);
        bindFilterParameters(query, cityId, statusFilter, genreId, languageId, formatId, titlePattern, minRating);
        query.setParameter("windowEndOffset", advanceWindowEndOffset());
        query.setParameter("limit", size);
        query.setParameter("offset", (long) page * size);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();

        if (rows.isEmpty()) {
            long totalElements = 0L;
            if (page > 0) {
                String countSql = baseCte + " SELECT COUNT(*) FROM candidates " + statusWhere;
                Query countQuery = entityManager.createNativeQuery(countSql);
                bindFilterParameters(countQuery, cityId, statusFilter, genreId, languageId, formatId, titlePattern,
                        minRating);
                countQuery.setParameter("windowEndOffset", advanceWindowEndOffset());
                totalElements = ((Number) countQuery.getSingleResult()).longValue();
            }
            int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / size);
            boolean last = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(List.of(), page, size, totalElements, totalPages, last);
        }

        long totalElements = ((Number) rows.getFirst()[14]).longValue();
        int totalPages = (int) Math.ceil((double) totalElements / size);
        boolean last = page >= totalPages - 1;

        List<Long> movieIds = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            movieIds.add(((Number) row[0]).longValue());
        }

        Map<Long, List<String>> languagesMap = loadLanguageNames(movieIds);
        Map<Long, List<String>> formatsMap = loadFormatCodes(movieIds);
        Map<Long, List<String>> genresMap = loadGenreNames(movieIds);

        List<MovieCardDto> content = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            long id = ((Number) row[0]).longValue();
            String cardTitle = (String) row[1];
            String watchUrl = CatalogValidation.normalizeYoutubeWatchUrl((String) row[12]);
            content.add(new MovieCardDto(
                    id,
                    cardTitle,
                    (String) row[2],
                    (String) row[3],
                    ((Number) row[4]).intValue(),
                    toBigDecimal(row[5]),
                    ((Number) row[6]).intValue(),
                    toLocalDate(row[7]),
                    DerivedMovieStatus.valueOf((String) row[8]),
                    languagesMap.getOrDefault(id, List.of()),
                    formatsMap.getOrDefault(id, List.of()),
                    genresMap.getOrDefault(id, List.of()),
                    (String) row[9],
                    row[10] != null ? ((Number) row[10]).longValue() : null,
                    (String) row[11],
                    watchUrl,
                    CatalogValidation.buildYoutubeSearchUrl(cardTitle),
                    (String) row[13]));
        }
        return new PageResponse<>(content, page, size, totalElements, totalPages, last);
    }

    private void bindFilterParameters(
            Query query,
            Long cityId,
            MovieStatusFilter statusFilter,
            Long genreId,
            Long languageId,
            Long formatId,
            String titlePattern,
            BigDecimal minRating) {
        if (cityId != null) {
            query.setParameter("cityId", cityId);
        }
        if (genreId != null) {
            query.setParameter("genreId", genreId);
        }
        if (languageId != null) {
            query.setParameter("languageId", languageId);
        }
        if (formatId != null) {
            query.setParameter("formatId", formatId);
        }
        if (titlePattern != null) {
            query.setParameter("titlePattern", titlePattern);
        }
        if (minRating != null) {
            query.setParameter("minRating", minRating);
        }
        if (statusFilter != MovieStatusFilter.ALL) {
            query.setParameter("derivedStatus", statusFilter.name());
        }
    }

    private int advanceWindowEndOffset() {
        int days = appProperties != null ? appProperties.booking().effectiveAdvanceBookingDays() : 15;
        return Math.max(0, days - 1);
    }

    private ValidatedLookups validateLookupsAndUrls(AdminMovieRequest req) {
        String posterUrl = CatalogValidation.validateOptionalHttpUrl(req.posterUrl(), "posterUrl");
        String trailerUrl = CatalogValidation.validateTrailerUrlForAdmin(req.trailerUrl());

        Set<Long> genreIds = new LinkedHashSet<>(req.genreIds());
        Set<Long> languageIds = new LinkedHashSet<>(req.languageIds());
        Set<Long> formatIds = new LinkedHashSet<>(req.formatIds());

        List<Genre> genres = genreIds.isEmpty() ? List.of() : genreRepository.findByIdIn(genreIds);
        List<Language> languages = languageIds.isEmpty() ? List.of() : languageRepository.findByIdIn(languageIds);
        List<Format> formats = formatIds.isEmpty() ? List.of() : formatRepository.findByIdIn(formatIds);

        List<Long> missingGenres = findMissingIds(genreIds, genres.stream().map(Genre::getId).toList());
        List<Long> missingLanguages = findMissingIds(languageIds, languages.stream().map(Language::getId).toList());
        List<Long> missingFormats = findMissingIds(formatIds, formats.stream().map(Format::getId).toList());

        if (!missingGenres.isEmpty() || !missingLanguages.isEmpty() || !missingFormats.isEmpty()) {
            List<String> parts = new ArrayList<>();
            if (!missingGenres.isEmpty()) {
                parts.add("genreIds=" + missingGenres);
            }
            if (!missingLanguages.isEmpty()) {
                parts.add("languageIds=" + missingLanguages);
            }
            if (!missingFormats.isEmpty()) {
                parts.add("formatIds=" + missingFormats);
            }
            throw new BadRequestException("INVALID_LOOKUP_IDS", "Unknown lookup IDs: " + String.join(", ", parts));
        }
        return new ValidatedLookups(genres, languages, formats, posterUrl, trailerUrl);
    }

    private void saveAssociations(
            Movie movie,
            List<Genre> genres,
            List<Language> languages,
            List<Format> formats,
            List<MovieCastRequest> castRequests) {
        if (!genres.isEmpty()) {
            movieGenreRepository.saveAll(genres.stream().map(g -> new MovieGenre(movie, g)).toList());
        }
        if (!languages.isEmpty()) {
            movieLanguageRepository.saveAll(languages.stream().map(l -> new MovieLanguage(movie, l)).toList());
        }
        if (!formats.isEmpty()) {
            movieFormatRepository.saveAll(formats.stream().map(f -> new MovieFormat(movie, f)).toList());
        }
        if (castRequests != null && !castRequests.isEmpty()) {
            List<MovieCast> castEntities = new ArrayList<>(castRequests.size());
            for (int i = 0; i < castRequests.size(); i++) {
                MovieCastRequest item = castRequests.get(i);
                int order = item.displayOrder() != null ? item.displayOrder() : i + 1;
                castEntities.add(new MovieCast(
                        movie,
                        item.personName(),
                        item.roleType(),
                        item.characterName(),
                        order));
            }
            movieCastRepository.saveAll(castEntities);
        }
        entityManager.flush();
    }

    private Map<Long, List<String>> loadLanguageNames(Collection<Long> movieIds) {
        Map<Long, List<String>> map = new HashMap<>();
        for (MovieLanguage ml : movieLanguageRepository.findWithLanguageByMovieIds(movieIds)) {
            map.computeIfAbsent(ml.getId().getMovieId(), k -> new ArrayList<>()).add(ml.getLanguage().getName());
        }
        return map;
    }

    private Map<Long, List<String>> loadFormatCodes(Collection<Long> movieIds) {
        Map<Long, List<String>> map = new HashMap<>();
        for (MovieFormat mf : movieFormatRepository.findWithFormatByMovieIds(movieIds)) {
            map.computeIfAbsent(mf.getId().getMovieId(), k -> new ArrayList<>()).add(mf.getFormat().getCode());
        }
        return map;
    }

    private Map<Long, List<String>> loadGenreNames(Collection<Long> movieIds) {
        Map<Long, List<String>> map = new HashMap<>();
        for (MovieGenre mg : movieGenreRepository.findWithGenreByMovieIds(movieIds)) {
            map.computeIfAbsent(mg.getId().getMovieId(), k -> new ArrayList<>()).add(mg.getGenre().getName());
        }
        return map;
    }

    private Map<Long, List<GenreDto>> loadAdminGenres(Collection<Long> movieIds) {
        Map<Long, List<GenreDto>> map = new LinkedHashMap<>();
        for (MovieGenre mg : movieGenreRepository.findWithGenreByMovieIds(movieIds)) {
            map.computeIfAbsent(mg.getId().getMovieId(), k -> new ArrayList<>())
                    .add(MetadataService.toDto(mg.getGenre()));
        }
        return map;
    }

    private Map<Long, List<LanguageDto>> loadAdminLanguages(Collection<Long> movieIds) {
        Map<Long, List<LanguageDto>> map = new LinkedHashMap<>();
        for (MovieLanguage ml : movieLanguageRepository.findWithLanguageByMovieIds(movieIds)) {
            map.computeIfAbsent(ml.getId().getMovieId(), k -> new ArrayList<>())
                    .add(MetadataService.toDto(ml.getLanguage()));
        }
        return map;
    }

    private Map<Long, List<FormatDto>> loadAdminFormats(Collection<Long> movieIds) {
        Map<Long, List<FormatDto>> map = new LinkedHashMap<>();
        for (MovieFormat mf : movieFormatRepository.findWithFormatByMovieIds(movieIds)) {
            map.computeIfAbsent(mf.getId().getMovieId(), k -> new ArrayList<>())
                    .add(MetadataService.toDto(mf.getFormat()));
        }
        return map;
    }

    private Map<Long, List<MovieCastDto>> loadCastByMovieIds(Collection<Long> movieIds) {
        Map<Long, List<MovieCastDto>> map = new LinkedHashMap<>();
        for (MovieCast mc : movieCastRepository.findByMovieIdInOrdered(movieIds)) {
            map.computeIfAbsent(mc.getMovie().getId(), k -> new ArrayList<>()).add(toCastDto(mc));
        }
        return map;
    }

    private Movie requireMovie(long id) {
        return movieRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("MOVIE_NOT_FOUND", "Movie not found"));
    }

    private static MovieStatusFilter parseStatusFilter(String raw, boolean hasTitle) {
        if (!StringUtils.hasText(raw)) {
            return hasTitle ? MovieStatusFilter.ALL : MovieStatusFilter.NOW_SHOWING;
        }
        try {
            return MovieStatusFilter.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_STATUS_FILTER",
                    "status must be one of NOW_SHOWING, COMING_SOON, ALL");
        }
    }

    private static MovieSortOption parseSortOption(String raw) {
        if (!StringUtils.hasText(raw)) {
            return MovieSortOption.POPULARITY;
        }
        try {
            return MovieSortOption.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_SORT_OPTION",
                    "sort must be one of POPULARITY, RATING_DESC, RELEASE_DESC");
        }
    }

    private static void validatePositiveOptionalId(Long value, String name) {
        if (value != null && value <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", name + " must be positive");
        }
    }

    private static List<Long> findMissingIds(Set<Long> requested, List<Long> found) {
        Set<Long> foundSet = Set.copyOf(found);
        return requested.stream().filter(id -> !foundSet.contains(id)).collect(Collectors.toList());
    }

    private static BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        return new BigDecimal(val.toString());
    }

    private static LocalDate toLocalDate(Object val) {
        if (val instanceof LocalDate ld) {
            return ld;
        }
        if (val instanceof Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        return LocalDate.parse(val.toString());
    }

    private static MovieCastDto toCastDto(MovieCast mc) {
        return new MovieCastDto(
                mc.getId(),
                mc.getPersonName(),
                mc.getRoleType(),
                mc.getCharacterName(),
                mc.getDisplayOrder(),
                mc.getPhotoUrl());
    }

    private static AdminMovieDto toAdminDto(
            Movie m,
            List<GenreDto> genres,
            List<LanguageDto> languages,
            List<FormatDto> formats,
            List<MovieCastDto> cast) {
        return new AdminMovieDto(
                m.getId(),
                m.getTitle(),
                m.getDescription(),
                m.getDurationMinutes(),
                m.getCertification(),
                m.getRating(),
                m.getVotesCount(),
                m.getReleaseDate(),
                m.getPosterUrl(),
                m.getTrailerUrl(),
                m.isActive(),
                genres,
                languages,
                formats,
                cast);
    }

    private record ValidatedLookups(
            List<Genre> genres,
            List<Language> languages,
            List<Format> formats,
            String posterUrl,
            String trailerUrl) {
    }
}
