package com.cinepulse.show;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.catalog.CityRepository;
import com.cinepulse.catalog.Format;
import com.cinepulse.catalog.FormatRepository;
import com.cinepulse.catalog.Language;
import com.cinepulse.catalog.LanguageRepository;
import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.MovieFormatId;
import com.cinepulse.catalog.MovieFormatRepository;
import com.cinepulse.catalog.MovieLanguageId;
import com.cinepulse.catalog.MovieLanguageRepository;
import com.cinepulse.catalog.MovieRepository;
import com.cinepulse.catalog.Screen;
import com.cinepulse.catalog.ScreenFormatId;
import com.cinepulse.catalog.ScreenFormatRepository;
import com.cinepulse.catalog.ScreenRepository;
import com.cinepulse.catalog.Seat;
import com.cinepulse.catalog.SeatRepository;
import com.cinepulse.catalog.Theater;
import com.cinepulse.catalog.TheaterRepository;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.GoneException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import com.cinepulse.config.AppProperties;
import com.cinepulse.pricing.PricingService;
import com.cinepulse.show.ShowDtos.AdminShowDto;
import com.cinepulse.show.ShowDtos.CreateShowRequest;
import com.cinepulse.show.ShowDtos.EffectiveSeatStatus;
import com.cinepulse.show.ShowDtos.MovieWithShowsDto;
import com.cinepulse.show.ShowDtos.PublicShowSummaryDto;
import com.cinepulse.show.ShowDtos.SeatLayoutDto;
import com.cinepulse.show.ShowDtos.SeatLayoutItemDto;
import com.cinepulse.show.ShowDtos.SeatTierDto;
import com.cinepulse.show.ShowDtos.ShowAvailabilityColor;
import com.cinepulse.show.ShowDtos.ShowFormatRef;
import com.cinepulse.show.ShowDtos.ShowLanguageRef;
import com.cinepulse.show.ShowDtos.ShowMovieRef;
import com.cinepulse.show.ShowDtos.ShowScreenRef;
import com.cinepulse.show.ShowDtos.ShowTheaterRef;
import com.cinepulse.show.ShowDtos.TheatreWithShowsDto;
import com.cinepulse.show.ShowDtos.TierPriceSummaryDto;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Show scheduling, atomic {@code show_seats} initialization with frozen prices,
 * and set-based public showtime/seat-layout queries.
 */
@Service
@Profile("!foundation-smoke")
public class ShowService {

    public static final int DEFAULT_BUFFER_MINUTES = 20;
    public static final int MIN_BUFFER_MINUTES = 0;
    public static final int MAX_BUFFER_MINUTES = 180;
    private static final int MAX_PAGE_SIZE = 50;

    private static final String INSERT_SHOW_SEAT_SQL = """
            INSERT INTO public.show_seats (show_id, seat_id, screen_id, price, status)
            VALUES (?, ?, ?, ?, 'AVAILABLE')
            """;

    private final EntityManager entityManager;
    private final JdbcTemplate jdbcTemplate;
    private final ShowRepository showRepository;
    private final MovieRepository movieRepository;
    private final ScreenRepository screenRepository;
    private final TheaterRepository theaterRepository;
    private final CityRepository cityRepository;
    private final LanguageRepository languageRepository;
    private final FormatRepository formatRepository;
    private final MovieLanguageRepository movieLanguageRepository;
    private final MovieFormatRepository movieFormatRepository;
    private final ScreenFormatRepository screenFormatRepository;
    private final SeatRepository seatRepository;
    private final PricingService pricingService;
    private final CatalogCacheService cacheService;
    private final AuditService auditService;
    private final AppProperties appProperties;
    private final Clock clock;

    public ShowService(
            EntityManager entityManager,
            JdbcTemplate jdbcTemplate,
            ShowRepository showRepository,
            MovieRepository movieRepository,
            ScreenRepository screenRepository,
            TheaterRepository theaterRepository,
            CityRepository cityRepository,
            LanguageRepository languageRepository,
            FormatRepository formatRepository,
            MovieLanguageRepository movieLanguageRepository,
            MovieFormatRepository movieFormatRepository,
            ScreenFormatRepository screenFormatRepository,
            SeatRepository seatRepository,
            PricingService pricingService,
            CatalogCacheService cacheService,
            AuditService auditService,
            AppProperties appProperties,
            Clock clock) {
        this.entityManager = entityManager;
        this.jdbcTemplate = jdbcTemplate;
        this.showRepository = showRepository;
        this.movieRepository = movieRepository;
        this.screenRepository = screenRepository;
        this.theaterRepository = theaterRepository;
        this.cityRepository = cityRepository;
        this.languageRepository = languageRepository;
        this.formatRepository = formatRepository;
        this.movieLanguageRepository = movieLanguageRepository;
        this.movieFormatRepository = movieFormatRepository;
        this.screenFormatRepository = screenFormatRepository;
        this.seatRepository = seatRepository;
        this.pricingService = pricingService;
        this.cacheService = cacheService;
        this.auditService = auditService;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    @Transactional
    public AdminShowDto createShow(long actorId, CreateShowRequest req) {
        int bufferMinutes = resolveBufferMinutes(req.bufferMinutes());
        BigDecimal normalizedBasePrice = normalizeAndValidateBasePrice(req.basePrice());

        Movie movie = movieRepository.findById(req.movieId())
                .orElseThrow(() -> new NotFoundException("MOVIE_NOT_FOUND", "Movie not found"));
        if (!movie.isActive()) {
            throw new ConflictException("INACTIVE_MOVIE", "Cannot schedule shows for an inactive movie");
        }

        Screen screen = screenRepository.findByIdWithTheater(req.screenId())
                .orElseThrow(() -> new NotFoundException("SCREEN_NOT_FOUND", "Screen not found"));
        Theater theater = screen.getTheater();
        if (!theater.isActive()) {
            throw new ConflictException("INACTIVE_THEATER", "Cannot schedule shows at an inactive theater");
        }

        Language language = languageRepository.findById(req.languageId())
                .orElseThrow(() -> new NotFoundException("LANGUAGE_NOT_FOUND", "Language not found"));
        Format format = formatRepository.findById(req.formatId())
                .orElseThrow(() -> new NotFoundException("FORMAT_NOT_FOUND", "Format not found"));

        if (!movieLanguageRepository.existsById(new MovieLanguageId(movie.getId(), language.getId()))) {
            throw new ConflictException(
                    "UNSUPPORTED_MOVIE_LANGUAGE",
                    "Movie does not support language " + language.getCode()
            );
        }
        if (!movieFormatRepository.existsById(new MovieFormatId(movie.getId(), format.getId()))) {
            throw new ConflictException(
                    "UNSUPPORTED_MOVIE_FORMAT",
                    "Movie does not support format " + format.getCode()
            );
        }
        if (!screenFormatRepository.existsById(new ScreenFormatId(screen.getId(), format.getId()))) {
            throw new ConflictException(
                    "UNSUPPORTED_SCREEN_FORMAT",
                    "Screen does not support format " + format.getCode()
            );
        }

        ZoneId theaterZone = ZoneId.of(theater.getTimezone());
        Instant startAt = parseStartAt(req.startAt(), theaterZone);
        Instant now = Instant.now(clock);
        if (!startAt.isAfter(now)) {
            throw new BadRequestException("PAST_SHOW_START_TIME", "Show startAt must be in the future");
        }

        Instant endAt = startAt.plusSeconds(movie.getDurationMinutes() * 60L);
        Instant cleaningEndAt = endAt.plusSeconds(bufferMinutes * 60L);

        Show show = new Show(
                movie,
                screen,
                language,
                format,
                startAt,
                endAt,
                bufferMinutes,
                cleaningEndAt,
                normalizedBasePrice,
                ShowStatus.SCHEDULED
        );
        Show saved = showRepository.saveAndFlush(show);

        List<Seat> activeSeats = seatRepository.findActiveWithCategoryByScreenId(screen.getId());
        if (!activeSeats.isEmpty()) {
            List<SeatPriceRow> rowsToInsert = new ArrayList<>(activeSeats.size());
            for (Seat seat : activeSeats) {
                BigDecimal frozenPrice = pricingService.calculateSeatPrice(
                        normalizedBasePrice,
                        seat.getSeatCategory().getDefaultMultiplier()
                );
                rowsToInsert.add(new SeatPriceRow(saved.getId(), seat.getId(), screen.getId(), frozenPrice));
            }
            jdbcTemplate.batchUpdate(
                    INSERT_SHOW_SEAT_SQL,
                    new BatchPreparedStatementSetter() {
                        @Override
                        public void setValues(PreparedStatement ps, int i) throws java.sql.SQLException {
                            SeatPriceRow row = rowsToInsert.get(i);
                            ps.setLong(1, row.showId());
                            ps.setLong(2, row.seatId());
                            ps.setLong(3, row.screenId());
                            ps.setBigDecimal(4, row.price());
                        }

                        @Override
                        public int getBatchSize() {
                            return rowsToInsert.size();
                        }
                    }
            );
        }

        auditService.record(
                actorId,
                "ADMIN_SHOW_CREATE",
                "shows",
                saved.getId(),
                Map.of(
                        "movieId", movie.getId(),
                        "screenId", screen.getId(),
                        "theaterId", theater.getId(),
                        "formatCode", format.getCode(),
                        "languageCode", language.getCode(),
                        "startAtUtc", startAt.toString(),
                        "seatCount", activeSeats.size()
                )
        );
        cacheService.evictCatalogCachesAfterCommit();

        return getAdminShow(saved.getId());
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminShowDto> listAdminShows(
            Long movieId,
            Long theaterId,
            Long screenId,
            String statusParam,
            String fromParam,
            String toParam,
            int page,
            int size) {
        validatePagination(page, size);
        validatePositiveOptionalId(movieId, "movieId");
        validatePositiveOptionalId(theaterId, "theaterId");
        validatePositiveOptionalId(screenId, "screenId");
        ShowStatus statusFilter = parseShowStatus(statusParam);
        Instant from = parseOptionalInstant(fromParam, "from");
        Instant to = parseOptionalInstant(toParam, "to");
        if (from != null && to != null && from.isAfter(to)) {
            throw new BadRequestException("INVALID_DATE_RANGE", "from must not be after to");
        }

        StringBuilder where = new StringBuilder(" WHERE 1 = 1 ");
        if (movieId != null) {
            where.append(" AND sh.movie_id = :movieId ");
        }
        if (theaterId != null) {
            where.append(" AND t.id = :theaterId ");
        }
        if (screenId != null) {
            where.append(" AND sh.screen_id = :screenId ");
        }
        if (statusFilter != null) {
            where.append(" AND sh.status = :status ");
        }
        if (from != null) {
            where.append(" AND sh.start_at >= :fromTs ");
        }
        if (to != null) {
            where.append(" AND sh.start_at <= :toTs ");
        }

        String selectSql = """
                SELECT
                  sh.id, sh.start_at, sh.end_at, sh.buffer_minutes, sh.cleaning_end_at, sh.base_price, sh.status,
                  m.id AS movie_id, m.title AS movie_title,
                  sc.id AS screen_id, sc.name AS screen_name,
                  t.id AS theater_id, t.name AS theater_name, t.timezone AS theater_tz,
                  l.id AS lang_id, l.code AS lang_code, l.name AS lang_name,
                  f.id AS fmt_id, f.code AS fmt_code, f.name AS fmt_name,
                  COALESCE(COUNT(ss.id), 0) AS total_seats,
                  COALESCE(COUNT(ss.id) FILTER (
                    WHERE ss.status = 'AVAILABLE' OR (ss.status = 'HOLD' AND ss.hold_expires_at <= NOW())
                  ), 0) AS available_seats,
                  COALESCE(COUNT(ss.id) FILTER (
                    WHERE ss.status = 'HOLD' AND ss.hold_expires_at > NOW()
                  ), 0) AS held_seats,
                  COALESCE(COUNT(ss.id) FILTER (WHERE ss.status = 'BOOKED'), 0) AS booked_seats,
                  COUNT(*) OVER() AS total_count
                FROM public.shows sh
                INNER JOIN public.movies m ON m.id = sh.movie_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                INNER JOIN public.languages l ON l.id = sh.language_id
                INNER JOIN public.formats f ON f.id = sh.format_id
                LEFT JOIN public.show_seats ss ON ss.show_id = sh.id
                %s
                GROUP BY sh.id, m.id, sc.id, t.id, l.id, f.id
                ORDER BY sh.start_at ASC, sh.id ASC
                LIMIT :limit OFFSET :offset
                """.formatted(where);

        Query query = entityManager.createNativeQuery(selectSql);
        bindAdminShowParams(query, movieId, theaterId, screenId, statusFilter, from, to);
        query.setParameter("limit", size);
        query.setParameter("offset", (long) page * size);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        if (rows.isEmpty()) {
            long totalElements = 0L;
            if (page > 0) {
                String countSql = """
                        SELECT COUNT(*)
                        FROM public.shows sh
                        INNER JOIN public.screens sc ON sc.id = sh.screen_id
                        INNER JOIN public.theaters t ON t.id = sc.theater_id
                        %s
                        """.formatted(where);
                Query countQuery = entityManager.createNativeQuery(countSql);
                bindAdminShowParams(countQuery, movieId, theaterId, screenId, statusFilter, from, to);
                totalElements = ((Number) countQuery.getSingleResult()).longValue();
            }
            int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / size);
            boolean last = totalPages == 0 || page >= totalPages - 1;
            return new PageResponse<>(List.of(), page, size, totalElements, totalPages, last);
        }

        long totalElements = ((Number) rows.getFirst()[24]).longValue();
        int totalPages = (int) Math.ceil((double) totalElements / size);
        boolean last = page >= totalPages - 1;

        List<Long> showIds = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            showIds.add(((Number) row[0]).longValue());
        }
        Map<Long, List<TierPriceSummaryDto>> tiersByShow = loadTierSummariesByShowIds(showIds);

        List<AdminShowDto> content = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            content.add(mapAdminShowRow(row, tiersByShow));
        }
        return new PageResponse<>(content, page, size, totalElements, totalPages, last);
    }

    @Transactional(readOnly = true)
    public AdminShowDto getAdminShow(long showId) {
        if (showId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "showId must be positive");
        }
        String sql = """
                SELECT
                  sh.id, sh.start_at, sh.end_at, sh.buffer_minutes, sh.cleaning_end_at, sh.base_price, sh.status,
                  m.id AS movie_id, m.title AS movie_title,
                  sc.id AS screen_id, sc.name AS screen_name,
                  t.id AS theater_id, t.name AS theater_name, t.timezone AS theater_tz,
                  l.id AS lang_id, l.code AS lang_code, l.name AS lang_name,
                  f.id AS fmt_id, f.code AS fmt_code, f.name AS fmt_name,
                  COALESCE(COUNT(ss.id), 0) AS total_seats,
                  COALESCE(COUNT(ss.id) FILTER (
                    WHERE ss.status = 'AVAILABLE' OR (ss.status = 'HOLD' AND ss.hold_expires_at <= NOW())
                  ), 0) AS available_seats,
                  COALESCE(COUNT(ss.id) FILTER (
                    WHERE ss.status = 'HOLD' AND ss.hold_expires_at > NOW()
                  ), 0) AS held_seats,
                  COALESCE(COUNT(ss.id) FILTER (WHERE ss.status = 'BOOKED'), 0) AS booked_seats
                FROM public.shows sh
                INNER JOIN public.movies m ON m.id = sh.movie_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                INNER JOIN public.languages l ON l.id = sh.language_id
                INNER JOIN public.formats f ON f.id = sh.format_id
                LEFT JOIN public.show_seats ss ON ss.show_id = sh.id
                WHERE sh.id = :showId
                GROUP BY sh.id, m.id, sc.id, t.id, l.id, f.id
                """;
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(sql)
                .setParameter("showId", showId)
                .getResultList();
        if (rows.isEmpty()) {
            throw new NotFoundException("SHOW_NOT_FOUND", "Show not found");
        }
        Map<Long, List<TierPriceSummaryDto>> tiersByShow = loadTierSummariesByShowIds(List.of(showId));
        return mapAdminShowRow(rows.getFirst(), tiersByShow);
    }

    @Transactional(readOnly = true)
    public List<TheatreWithShowsDto> getMovieShowsGrouped(
            long movieId,
            long cityId,
            String dateParam,
            Long formatId,
            Long languageId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Boolean cancellableOnly) {
        if (movieId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "movieId must be positive");
        }
        if (cityId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "cityId must be positive");
        }
        LocalDate targetDate = parseStrictLocalDate(dateParam);
        validatePositiveOptionalId(formatId, "formatId");
        validatePositiveOptionalId(languageId, "languageId");
        validatePriceRange(minPrice, maxPrice);

        Movie movie = movieRepository.findById(movieId)
                .filter(Movie::isActive)
                .orElseThrow(() -> new NotFoundException("MOVIE_NOT_FOUND", "Movie not found"));
        if (!cityRepository.existsById(cityId)) {
            throw new NotFoundException("CITY_NOT_FOUND", "City not found");
        }
        validateDateWithinBookingWindow(targetDate, ZoneId.of("Asia/Kolkata"));
        // Keep reference active check visible to query planner
        if (!movie.isActive()) {
            throw new NotFoundException("MOVIE_NOT_FOUND", "Movie not found");
        }

        StringBuilder where = new StringBuilder("""
                WHERE sh.movie_id = :movieId
                  AND t.city_id = :cityId
                  AND t.is_active = TRUE
                  AND sh.status = 'SCHEDULED'
                  AND sh.start_at > NOW()
                  AND (sh.start_at AT TIME ZONE t.timezone)::date = :targetDate
                """);
        if (formatId != null) {
            where.append(" AND sh.format_id = :formatId ");
        }
        if (languageId != null) {
            where.append(" AND sh.language_id = :languageId ");
        }
        if (Boolean.TRUE.equals(cancellableOnly)) {
            where.append(" AND t.allows_cancellation = TRUE ");
        }

        StringBuilder having = new StringBuilder();
        if (minPrice != null || maxPrice != null) {
            having.append(" HAVING COUNT(ss.id) > 0 ");
            if (minPrice != null) {
                having.append(" AND MAX(ss.price) >= :minPrice ");
            }
            if (maxPrice != null) {
                having.append(" AND MIN(ss.price) <= :maxPrice ");
            }
        }

        String sql = """
                SELECT
                  t.id AS theater_id, t.name AS theater_name, t.area, t.address, t.timezone, t.allows_cancellation,
                  sh.id AS show_id, sc.id AS screen_id, sc.name AS screen_name, sh.start_at,
                  f.code AS format_code, l.name AS language_name,
                  COALESCE(COUNT(ss.id), 0) AS total_seats,
                  COALESCE(COUNT(ss.id) FILTER (
                    WHERE ss.status = 'AVAILABLE' OR (ss.status = 'HOLD' AND ss.hold_expires_at <= NOW())
                  ), 0) AS available_seats
                FROM public.shows sh
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                INNER JOIN public.formats f ON f.id = sh.format_id
                INNER JOIN public.languages l ON l.id = sh.language_id
                LEFT JOIN public.show_seats ss ON ss.show_id = sh.id
                %s
                GROUP BY t.id, sc.id, sh.id, f.id, l.id
                %s
                ORDER BY t.name ASC, t.id ASC, sh.start_at ASC, sh.id ASC
                """.formatted(where, having);

        Query query = entityManager.createNativeQuery(sql);
        query.setParameter("movieId", movieId);
        query.setParameter("cityId", cityId);
        query.setParameter("targetDate", targetDate);
        if (formatId != null) {
            query.setParameter("formatId", formatId);
        }
        if (languageId != null) {
            query.setParameter("languageId", languageId);
        }
        if (minPrice != null) {
            query.setParameter("minPrice", minPrice);
        }
        if (maxPrice != null) {
            query.setParameter("maxPrice", maxPrice);
        }

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        if (rows.isEmpty()) {
            return List.of();
        }

        List<Long> showIds = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            showIds.add(((Number) row[6]).longValue());
        }
        Map<Long, List<TierPriceSummaryDto>> tiersByShow = loadTierSummariesByShowIds(showIds);

        Map<Long, TheatreAccumulator> grouped = new LinkedHashMap<>();
        for (Object[] row : rows) {
            long theaterId = ((Number) row[0]).longValue();
            String timezone = (String) row[4];
            boolean allowsCancellation = Boolean.TRUE.equals(row[5]);
            TheatreAccumulator acc = grouped.computeIfAbsent(theaterId, k -> new TheatreAccumulator(
                    theaterId,
                    (String) row[1],
                    (String) row[2],
                    (String) row[3],
                    timezone,
                    allowsCancellation,
                    new ArrayList<>()));

            long showId = ((Number) row[6]).longValue();
            long screenId = ((Number) row[7]).longValue();
            String screenName = (String) row[8];
            Instant startAtUtc = toInstant(row[9]);
            ZoneId zone = ZoneId.of(timezone);
            String startAtLocal = formatLocalDateTime(startAtUtc, zone);
            LocalDate localDate = startAtUtc.atZone(zone).toLocalDate();
            String formatCode = (String) row[10];
            String languageName = (String) row[11];
            int totalSeats = ((Number) row[12]).intValue();
            int availableSeats = ((Number) row[13]).intValue();

            acc.shows().add(new PublicShowSummaryDto(
                    showId,
                    screenId,
                    screenName,
                    startAtUtc,
                    startAtLocal,
                    localDate,
                    formatCode,
                    languageName,
                    allowsCancellation,
                    availableSeats,
                    totalSeats,
                    computeStatusColor(availableSeats, totalSeats, appProperties.show().fillingFastPercent()),
                    tiersByShow.getOrDefault(showId, List.of())));
        }

        return grouped.values().stream()
                .map(t -> new TheatreWithShowsDto(
                        t.id(),
                        t.name(),
                        t.area(),
                        t.address(),
                        t.timezone(),
                        t.allowsCancellation(),
                        t.shows()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MovieWithShowsDto> getTheaterShowsGrouped(long theaterId, String dateParam) {
        if (theaterId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "theaterId must be positive");
        }
        LocalDate targetDate = parseStrictLocalDate(dateParam);

        Theater theater = theaterRepository.findById(theaterId)
                .filter(Theater::isActive)
                .orElseThrow(() -> new NotFoundException("THEATER_NOT_FOUND", "Theater not found"));

        ZoneId theaterZone = ZoneId.of(theater.getTimezone());
        validateDateWithinBookingWindow(targetDate, theaterZone);
        boolean allowsCancellation = theater.isAllowsCancellation();

        String sql = """
                SELECT
                  m.id AS movie_id, m.title, m.certification, m.duration_minutes, m.poster_url, m.rating,
                  sh.id AS show_id, sc.id AS screen_id, sc.name AS screen_name, sh.start_at,
                  f.code AS format_code, l.name AS language_name,
                  COALESCE(COUNT(ss.id), 0) AS total_seats,
                  COALESCE(COUNT(ss.id) FILTER (
                    WHERE ss.status = 'AVAILABLE' OR (ss.status = 'HOLD' AND ss.hold_expires_at <= NOW())
                  ), 0) AS available_seats
                FROM public.shows sh
                INNER JOIN public.movies m ON m.id = sh.movie_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                INNER JOIN public.formats f ON f.id = sh.format_id
                INNER JOIN public.languages l ON l.id = sh.language_id
                LEFT JOIN public.show_seats ss ON ss.show_id = sh.id
                WHERE t.id = :theaterId
                  AND t.is_active = TRUE
                  AND m.is_active = TRUE
                  AND sh.status = 'SCHEDULED'
                  AND sh.start_at > NOW()
                  AND (sh.start_at AT TIME ZONE t.timezone)::date = :targetDate
                GROUP BY m.id, sc.id, sh.id, f.id, l.id
                ORDER BY m.title ASC, m.id ASC, sh.start_at ASC, sh.id ASC
                """;

        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(sql)
                .setParameter("theaterId", theaterId)
                .setParameter("targetDate", targetDate)
                .getResultList();
        if (rows.isEmpty()) {
            return List.of();
        }

        List<Long> showIds = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            showIds.add(((Number) row[6]).longValue());
        }
        Map<Long, List<TierPriceSummaryDto>> tiersByShow = loadTierSummariesByShowIds(showIds);

        Map<Long, MovieAccumulator> grouped = new LinkedHashMap<>();
        for (Object[] row : rows) {
            long movieId = ((Number) row[0]).longValue();
            MovieAccumulator acc = grouped.computeIfAbsent(movieId, k -> new MovieAccumulator(
                    movieId,
                    (String) row[1],
                    (String) row[2],
                    ((Number) row[3]).intValue(),
                    (String) row[4],
                    toBigDecimal(row[5]),
                    new ArrayList<>()));

            long showId = ((Number) row[6]).longValue();
            long screenId = ((Number) row[7]).longValue();
            String screenName = (String) row[8];
            Instant startAtUtc = toInstant(row[9]);
            String startAtLocal = formatLocalDateTime(startAtUtc, theaterZone);
            LocalDate localDate = startAtUtc.atZone(theaterZone).toLocalDate();
            String formatCode = (String) row[10];
            String languageName = (String) row[11];
            int totalSeats = ((Number) row[12]).intValue();
            int availableSeats = ((Number) row[13]).intValue();

            acc.shows().add(new PublicShowSummaryDto(
                    showId,
                    screenId,
                    screenName,
                    startAtUtc,
                    startAtLocal,
                    localDate,
                    formatCode,
                    languageName,
                    allowsCancellation,
                    availableSeats,
                    totalSeats,
                    computeStatusColor(availableSeats, totalSeats, appProperties.show().fillingFastPercent()),
                    tiersByShow.getOrDefault(showId, List.of())));
        }

        return grouped.values().stream()
                .map(m -> new MovieWithShowsDto(
                        m.id(),
                        m.title(),
                        m.certification(),
                        m.durationMinutes(),
                        m.posterUrl(),
                        m.rating(),
                        m.shows()))
                .toList();
    }

    @Transactional(readOnly = true)
    public SeatLayoutDto getSeatLayout(long showId, Long callerUserId) {
        if (showId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "showId must be positive");
        }

        String showSql = """
                SELECT
                  sh.id, sh.status, sh.start_at, NOW() AS db_now,
                  m.id AS movie_id, m.title AS movie_title, m.is_active AS movie_active,
                  t.id AS theater_id, t.name AS theater_name, t.timezone, t.allows_cancellation, t.is_active AS theater_active,
                  sc.id AS screen_id, sc.name AS screen_name,
                  f.code AS format_code, l.name AS language_name
                FROM public.shows sh
                INNER JOIN public.movies m ON m.id = sh.movie_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                INNER JOIN public.formats f ON f.id = sh.format_id
                INNER JOIN public.languages l ON l.id = sh.language_id
                WHERE sh.id = :showId
                """;
        @SuppressWarnings("unchecked")
        List<Object[]> showRows = entityManager.createNativeQuery(showSql)
                .setParameter("showId", showId)
                .getResultList();
        if (showRows.isEmpty()) {
            throw new NotFoundException("SHOW_NOT_FOUND", "Show not found");
        }

        Object[] sh = showRows.getFirst();
        ShowStatus status = ShowStatus.valueOf((String) sh[1]);
        Instant startAtUtc = toInstant(sh[2]);
        Instant dbNow = toInstant(sh[3]);
        boolean movieActive = Boolean.TRUE.equals(sh[6]);
        boolean theaterActive = Boolean.TRUE.equals(sh[11]);

        if (status == ShowStatus.CANCELLED) {
            throw new GoneException("SHOW_CANCELLED", "This show has been cancelled");
        }
        if (status == ShowStatus.COMPLETED || !startAtUtc.isAfter(dbNow)) {
            throw new GoneException("SHOW_ALREADY_STARTED", "This show has already started or ended");
        }
        if (!movieActive || !theaterActive) {
            throw new NotFoundException("SHOW_NOT_FOUND", "Show is not available");
        }

        String seatsSql = """
                SELECT
                  ss.seat_id, ss.screen_id, ss.price, ss.status, ss.held_by_user_id, ss.hold_expires_at,
                  s.seat_row, s.seat_number, s.seat_col,
                  cat.id AS category_id, cat.name AS category_name, cat.display_order
                FROM public.show_seats ss
                INNER JOIN public.seats s ON s.id = ss.seat_id AND s.screen_id = ss.screen_id
                INNER JOIN public.seat_categories cat ON cat.id = s.seat_category_id
                WHERE ss.show_id = :showId
                ORDER BY s.seat_row ASC, s.seat_col ASC, s.id ASC
                """;
        @SuppressWarnings("unchecked")
        List<Object[]> seatRows = entityManager.createNativeQuery(seatsSql)
                .setParameter("showId", showId)
                .getResultList();

        List<SeatLayoutItemDto> seatItems = new ArrayList<>(seatRows.size());
        Set<String> rowLabels = new LinkedHashSet<>();
        Map<Long, TierAccumulator> tierMap = new LinkedHashMap<>();
        int maxColumns = 0;
        int availableSeats = 0;

        for (Object[] row : seatRows) {
            long seatId = ((Number) row[0]).longValue();
            long screenId = ((Number) row[1]).longValue();
            BigDecimal price = toBigDecimal(row[2]);
            ShowSeatStatus rawStatus = ShowSeatStatus.valueOf((String) row[3]);
            Long heldByUserId = row[4] == null ? null : ((Number) row[4]).longValue();
            Instant holdExpiresAt = row[5] == null ? null : toInstant(row[5]);
            String seatRow = (String) row[6];
            String seatNumber = (String) row[7];
            int seatCol = ((Number) row[8]).intValue();
            long categoryId = ((Number) row[9]).longValue();
            String categoryName = (String) row[10];
            int displayOrder = ((Number) row[11]).intValue();

            EffectiveSeatStatus effectiveStatus = computeEffectiveSeatStatus(
                    rawStatus, heldByUserId, holdExpiresAt, dbNow, callerUserId);
            if (effectiveStatus == EffectiveSeatStatus.AVAILABLE) {
                availableSeats++;
            }
            rowLabels.add(seatRow);
            if (seatCol > maxColumns) {
                maxColumns = seatCol;
            }
            tierMap.compute(categoryId, (id, acc) -> {
                if (acc == null) {
                    return new TierAccumulator(categoryId, categoryName, displayOrder, price, price);
                }
                return new TierAccumulator(
                        categoryId,
                        categoryName,
                        displayOrder,
                        acc.minPrice().min(price),
                        acc.maxPrice().max(price));
            });
            seatItems.add(new SeatLayoutItemDto(
                    seatId,
                    seatRow,
                    seatNumber,
                    seatCol,
                    seatNumber,
                    categoryId,
                    categoryName,
                    effectiveStatus,
                    price,
                    screenId));
        }

        List<SeatTierDto> tiers = tierMap.values().stream()
                .sorted(java.util.Comparator.comparingInt(TierAccumulator::displayOrder)
                        .thenComparingLong(TierAccumulator::categoryId))
                .map(t -> new SeatTierDto(t.categoryId(), t.name(), t.minPrice(), t.maxPrice(), t.minPrice()))
                .toList();

        long movieId = ((Number) sh[4]).longValue();
        String movieTitle = (String) sh[5];
        long theaterId = ((Number) sh[7]).longValue();
        String theaterName = (String) sh[8];
        String timezone = (String) sh[9];
        boolean allowsCancellation = Boolean.TRUE.equals(sh[10]);
        long screenId = ((Number) sh[12]).longValue();
        String screenName = (String) sh[13];
        String formatCode = (String) sh[14];
        String languageName = (String) sh[15];

        ZoneId zone = ZoneId.of(timezone);
        int totalSeats = seatItems.size();

        return new SeatLayoutDto(
                showId,
                movieId,
                movieTitle,
                theaterId,
                theaterName,
                screenId,
                screenName,
                timezone,
                formatCode,
                languageName,
                allowsCancellation,
                startAtUtc,
                formatLocalDateTime(startAtUtc, zone),
                startAtUtc.atZone(zone).toLocalDate(),
                availableSeats,
                totalSeats,
                computeStatusColor(availableSeats, totalSeats, appProperties.show().fillingFastPercent()),
                List.copyOf(rowLabels),
                maxColumns,
                tiers,
                seatItems);
    }

    /**
     * Helper exposed for Booking/Show locking checks (Prompt #10).
     */
    @Transactional(readOnly = true)
    public Show requireBookableShow(long showId) {
        if (showId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "showId must be positive");
        }
        Show show = showRepository.findByIdWithRelations(showId)
                .orElseThrow(() -> new NotFoundException("SHOW_NOT_FOUND", "Show not found"));
        if (show.getStatus() == ShowStatus.CANCELLED) {
            throw new ConflictException("SHOW_CANCELLED", "Show has been cancelled");
        }
        if (show.getStatus() == ShowStatus.COMPLETED || !show.getStartAt().isAfter(Instant.now(clock))) {
            throw new ConflictException("SHOW_ALREADY_STARTED", "Show has already started or ended");
        }
        if (!show.getMovie().isActive() || !show.getScreen().getTheater().isActive()) {
            throw new ConflictException("SHOW_UNAVAILABLE", "Show is not available for booking");
        }
        return show;
    }

    /**
     * Step 1 of idempotent show cancellation: locks the show row, marks {@code CANCELLED},
     * writes an {@code ADMIN_SHOW_CANCEL} audit entry when transitioning from {@code SCHEDULED},
     * and evicts catalog discovery caches post-commit.
     */
    @Transactional
    public ShowStatus cancelShowHeaderAndEvictCache(long actorAdminId, long showId) {
        if (showId <= 0) {
            throw new BadRequestException("INVALID_SHOW_ID", "showId must be positive");
        }
        Show show = showRepository.findByIdForUpdate(showId)
                .orElseThrow(() -> new NotFoundException("SHOW_NOT_FOUND", "Show not found"));
        if (show.getStatus() == ShowStatus.COMPLETED) {
            throw new ConflictException("SHOW_ALREADY_COMPLETED", "Completed show cannot be cancelled");
        }
        if (show.getStatus() == ShowStatus.SCHEDULED) {
            show.markCancelled();
            showRepository.saveAndFlush(show);
            auditService.record(
                    actorAdminId,
                    "ADMIN_SHOW_CANCEL",
                    "SHOW",
                    show.getId(),
                    Map.of(
                            "showId", show.getId(),
                            "previousStatus", ShowStatus.SCHEDULED.name(),
                            "newStatus", ShowStatus.CANCELLED.name()
                    )
            );
        }
        cacheService.evictCatalogCachesAfterCommit();
        return show.getStatus();
    }

    /**
     * Spec Section 9.3 effective seat status mapping:
     * AVAILABLE -> AVAILABLE;
     * HOLD with holdExpiresAt <= now -> AVAILABLE (auto-healed on display);
     * HOLD (unexpired) owned by callerUserId -> HELD_BY_ME;
     * HOLD (unexpired) owned by another user or anonymous -> HOLD;
     * BOOKED -> BOOKED.
     */
    public static EffectiveSeatStatus computeEffectiveSeatStatus(
            ShowSeatStatus rawStatus,
            Long heldByUserId,
            Instant holdExpiresAt,
            Instant referenceNow,
            Long callerUserId) {
        return switch (rawStatus) {
            case AVAILABLE -> EffectiveSeatStatus.AVAILABLE;
            case BOOKED -> EffectiveSeatStatus.BOOKED;
            case HOLD -> {
                if (holdExpiresAt == null || !holdExpiresAt.isAfter(referenceNow)) {
                    yield EffectiveSeatStatus.AVAILABLE;
                }
                if (callerUserId != null && callerUserId.equals(heldByUserId)) {
                    yield EffectiveSeatStatus.HELD_BY_ME;
                }
                yield EffectiveSeatStatus.HOLD;
            }
        };
    }

    /**
     * Spec Section 4.11 availability bucket color without floating-point rounding
     * drift:
     * available == 0 (or total == 0) -> SOLD_OUT;
     * available >= fillingFastPercent% of total (available * 100 >= total *
     * fillingFastPercent) -> GREEN;
     * otherwise (0 < available < fillingFastPercent% of total) -> AMBER.
     */
    public static ShowAvailabilityColor computeStatusColor(int availableSeats, int totalSeats) {
        return computeStatusColor(availableSeats, totalSeats, 25);
    }

    public static ShowAvailabilityColor computeStatusColor(
            int availableSeats,
            int totalSeats,
            int fillingFastPercent) {
        if (totalSeats <= 0 || availableSeats <= 0) {
            return ShowAvailabilityColor.SOLD_OUT;
        }
        if ((long) availableSeats * 100L >= (long) totalSeats * (long) fillingFastPercent) {
            return ShowAvailabilityColor.GREEN;
        }
        return ShowAvailabilityColor.AMBER;
    }

    public static Instant parseStartAt(String rawStartAt, ZoneId theaterZone) {
        if (!StringUtils.hasText(rawStartAt)) {
            throw new BadRequestException("INVALID_START_TIME", "startAt is required");
        }
        String trimmed = rawStartAt.trim();
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException ignored) {
            // Fall through and attempt local date-time parsing in theater timezone
        }
        final LocalDateTime localDateTime;
        try {
            localDateTime = LocalDateTime.parse(trimmed);
        } catch (DateTimeParseException ex) {
            throw new BadRequestException(
                    "INVALID_START_TIME",
                    "startAt must be a valid ISO-8601 date-time with or without timezone offset");
        }
        List<ZoneOffset> validOffsets = theaterZone.getRules().getValidOffsets(localDateTime);
        if (validOffsets.isEmpty()) {
            throw new BadRequestException(
                    "INVALID_LOCAL_TIME",
                    "Local startAt does not exist in theater timezone " + theaterZone.getId());
        }
        if (validOffsets.size() > 1) {
            throw new BadRequestException(
                    "AMBIGUOUS_LOCAL_TIME",
                    "Local startAt is ambiguous in theater timezone " + theaterZone.getId()
                            + "; provide an explicit offset");
        }
        return localDateTime.atZone(theaterZone).toInstant();
    }

    private static int resolveBufferMinutes(Integer requested) {
        int value = requested != null ? requested : DEFAULT_BUFFER_MINUTES;
        if (value < MIN_BUFFER_MINUTES || value > MAX_BUFFER_MINUTES) {
            throw new BadRequestException(
                    "INVALID_BUFFER_MINUTES",
                    "bufferMinutes must be between " + MIN_BUFFER_MINUTES + " and " + MAX_BUFFER_MINUTES);
        }
        return value;
    }

    private static BigDecimal normalizeAndValidateBasePrice(BigDecimal basePrice) {
        if (basePrice == null || basePrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("INVALID_BASE_PRICE", "basePrice must be greater than zero");
        }
        if (basePrice.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("INVALID_BASE_PRICE", "basePrice supports at most 2 decimal places");
        }
        return basePrice.setScale(2, RoundingMode.UNNECESSARY);
    }

    private Map<Long, List<TierPriceSummaryDto>> loadTierSummariesByShowIds(Collection<Long> showIds) {
        Map<Long, List<TierPriceSummaryDto>> map = new LinkedHashMap<>();
        if (showIds == null || showIds.isEmpty()) {
            return map;
        }
        String sql = """
                SELECT
                  ss.show_id,
                  cat.name AS category_name,
                  MIN(ss.price) AS min_price,
                  MAX(ss.price) AS max_price
                FROM public.show_seats ss
                INNER JOIN public.seats s ON s.id = ss.seat_id AND s.screen_id = ss.screen_id
                INNER JOIN public.seat_categories cat ON cat.id = s.seat_category_id
                WHERE ss.show_id IN (:showIds)
                GROUP BY ss.show_id, cat.id, cat.name, cat.display_order
                ORDER BY ss.show_id ASC, cat.display_order ASC, cat.id ASC
                """;
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(sql)
                .setParameter("showIds", showIds)
                .getResultList();
        for (Object[] row : rows) {
            long showId = ((Number) row[0]).longValue();
            map.computeIfAbsent(showId, k -> new ArrayList<>())
                    .add(new TierPriceSummaryDto(
                            (String) row[1],
                            toBigDecimal(row[2]),
                            toBigDecimal(row[3])));
        }
        return map;
    }

    private static AdminShowDto mapAdminShowRow(
            Object[] row,
            Map<Long, List<TierPriceSummaryDto>> tiersByShow) {
        long showId = ((Number) row[0]).longValue();
        Instant startAtUtc = toInstant(row[1]);
        Instant endAt = toInstant(row[2]);
        int bufferMinutes = ((Number) row[3]).intValue();
        Instant cleaningEndAt = toInstant(row[4]);
        BigDecimal basePrice = toBigDecimal(row[5]);
        ShowStatus status = ShowStatus.valueOf((String) row[6]);

        ShowMovieRef movie = new ShowMovieRef(((Number) row[7]).longValue(), (String) row[8]);
        ShowScreenRef screen = new ShowScreenRef(((Number) row[9]).longValue(), (String) row[10]);
        String timezone = (String) row[13];
        ShowTheaterRef theater = new ShowTheaterRef(((Number) row[11]).longValue(), (String) row[12], timezone);
        ShowLanguageRef language = new ShowLanguageRef(((Number) row[14]).longValue(), (String) row[15],
                (String) row[16]);
        ShowFormatRef format = new ShowFormatRef(((Number) row[17]).longValue(), (String) row[18], (String) row[19]);

        int totalSeats = ((Number) row[20]).intValue();
        int availableSeats = ((Number) row[21]).intValue();
        int heldSeats = ((Number) row[22]).intValue();
        int bookedSeats = ((Number) row[23]).intValue();

        ZoneId zone = ZoneId.of(timezone);
        return new AdminShowDto(
                showId,
                movie,
                screen,
                theater,
                language,
                format,
                startAtUtc,
                formatLocalDateTime(startAtUtc, zone),
                startAtUtc.atZone(zone).toLocalDate(),
                endAt,
                cleaningEndAt,
                bufferMinutes,
                basePrice,
                status,
                totalSeats,
                availableSeats,
                heldSeats,
                bookedSeats,
                tiersByShow.getOrDefault(showId, List.of()));
    }

    private static void bindAdminShowParams(
            Query query,
            Long movieId,
            Long theaterId,
            Long screenId,
            ShowStatus statusFilter,
            Instant from,
            Instant to) {
        if (movieId != null) {
            query.setParameter("movieId", movieId);
        }
        if (theaterId != null) {
            query.setParameter("theaterId", theaterId);
        }
        if (screenId != null) {
            query.setParameter("screenId", screenId);
        }
        if (statusFilter != null) {
            query.setParameter("status", statusFilter.name());
        }
        if (from != null) {
            query.setParameter("fromTs", Timestamp.from(from));
        }
        if (to != null) {
            query.setParameter("toTs", Timestamp.from(to));
        }
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("INVALID_PAGINATION", "page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("INVALID_PAGINATION", "size must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    private static void validatePositiveOptionalId(Long value, String name) {
        if (value != null && value <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", name + " must be positive");
        }
    }

    private static ShowStatus parseShowStatus(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return ShowStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_SHOW_STATUS",
                    "status must be one of SCHEDULED, CANCELLED, COMPLETED");
        }
    }

    private static Instant parseOptionalInstant(String raw, String paramName) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim()).toInstant();
        } catch (DateTimeParseException ex) {
            throw new BadRequestException(
                    "INVALID_DATE_TIME",
                    paramName + " must be a valid ISO-8601 timestamp with timezone offset");
        }
    }

    private static LocalDate parseStrictLocalDate(String rawDate) {
        if (!StringUtils.hasText(rawDate)) {
            throw new BadRequestException("INVALID_DATE", "date query parameter (YYYY-MM-DD) is required");
        }
        try {
            return LocalDate.parse(rawDate.trim(), DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException ex) {
            throw new BadRequestException("INVALID_DATE", "date must follow YYYY-MM-DD format");
        }
    }

    private static void validatePriceRange(BigDecimal minPrice, BigDecimal maxPrice) {
        if (minPrice != null && minPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_PRICE_RANGE", "minPrice must not be negative");
        }
        if (maxPrice != null && maxPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("INVALID_PRICE_RANGE", "maxPrice must not be negative");
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BadRequestException("INVALID_PRICE_RANGE", "minPrice must not exceed maxPrice");
        }
    }

    private static String formatLocalDateTime(Instant instant, ZoneId zone) {
        return OffsetDateTime.ofInstant(instant, zone).toString();
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Instant inst) {
            return inst;
        }
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        return OffsetDateTime.parse(value.toString()).toInstant();
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd.setScale(2, RoundingMode.HALF_UP);
        }
        return new BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_UP);
    }

    private void validateDateWithinBookingWindow(LocalDate targetDate, ZoneId zone) {
        int days = Math.max(1, appProperties.booking().effectiveAdvanceBookingDays());
        LocalDate firstDate = LocalDate.now(clock.withZone(zone));
        LocalDate lastDate = firstDate.plusDays(days - 1L);
        if (targetDate.isBefore(firstDate) || targetDate.isAfter(lastDate)) {
            throw new BadRequestException(
                    "DATE_OUT_OF_RANGE",
                    "Selected date must be between " + firstDate + " and " + lastDate
            );
        }
    }

    private record SeatPriceRow(long showId, long seatId, long screenId, BigDecimal price) {
    }

    private record TheatreAccumulator(
            Long id,
            String name,
            String area,
            String address,
            String timezone,
            boolean allowsCancellation,
            List<PublicShowSummaryDto> shows) {
    }

    private record MovieAccumulator(
            Long id,
            String title,
            String certification,
            Integer durationMinutes,
            String posterUrl,
            BigDecimal rating,
            List<PublicShowSummaryDto> shows) {
    }

    private record TierAccumulator(
            long categoryId,
            String name,
            int displayOrder,
            BigDecimal minPrice,
            BigDecimal maxPrice) {
    }
}
