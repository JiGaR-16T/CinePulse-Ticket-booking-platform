package com.cinepulse.show;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.common.ConflictException;
import com.cinepulse.show.ShowDtos.CreateShowRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Lightweight, storage-safe rolling show maintainer for constrained databases (e.g. Neon Free 1 GB).
 * <p>
 * Prunes unbooked past shows (show_seats cascade via FK; booked shows are never deleted) and keeps
 * only a small rolling window of upcoming shows in configured cities without ever provisioning
 * overflow screens.
 */
@Service
@Profile("!foundation-smoke")
public class RollingShowMaintainer {

    private static final Logger log = LoggerFactory.getLogger(RollingShowMaintainer.class);
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");
    private static final List<LocalTime> ROLLING_SLOTS = List.of(
            LocalTime.of(10, 0),
            LocalTime.of(13, 15),
            LocalTime.of(16, 30),
            LocalTime.of(19, 45),
            LocalTime.of(22, 30)
    );

    private final ShowService showService;
    private final JdbcTemplate jdbcTemplate;
    private final CatalogCacheService cacheService;
    private final Clock clock;
    private final boolean enabled;
    private final int rollingDays;
    private final List<String> targetCities;
    private final int showsPerMoviePerDay;
    private final BigDecimal basePrice;
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Autowired
    public RollingShowMaintainer(
            ShowService showService,
            JdbcTemplate jdbcTemplate,
            CatalogCacheService cacheService,
            Clock clock,
            @Value("${cinepulse.show.rolling-enabled:false}") boolean enabled,
            @Value("${cinepulse.show.rolling-days:4}") int rollingDays,
            @Value("${cinepulse.show.rolling-cities:Mumbai}") String rollingCitiesCsv,
            @Value("${cinepulse.show.rolling-shows-per-movie-per-day:2}") int showsPerMoviePerDay,
            @Value("${cinepulse.show.rolling-base-price:200.00}") BigDecimal basePrice
    ) {
        this.showService = showService;
        this.jdbcTemplate = jdbcTemplate;
        this.cacheService = cacheService;
        this.clock = clock;
        this.enabled = enabled;
        this.rollingDays = Math.max(1, Math.min(rollingDays, 7));
        this.targetCities = parseCities(rollingCitiesCsv);
        this.showsPerMoviePerDay = Math.max(1, Math.min(showsPerMoviePerDay, 4));
        this.basePrice = basePrice == null ? new BigDecimal("200.00") : basePrice;
    }

    @Order(20)
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!enabled) {
            return;
        }
        CompletableFuture.runAsync(this::runSafely);
    }

    @Scheduled(
            fixedDelayString = "${cinepulse.show.rolling-interval-ms:21600000}",
            initialDelayString = "${cinepulse.show.rolling-initial-delay-ms:21600000}"
    )
    public void scheduledMaintain() {
        if (!enabled) {
            return;
        }
        runSafely();
    }

    private void runSafely() {
        try {
            MaintainResult result = maintainOnce();
            if (result.prunedShows() > 0 || result.createdShows() > 0) {
                log.info(
                        "RollingShowMaintainer pruned={} created={} cities={} days={}",
                        result.prunedShows(),
                        result.createdShows(),
                        targetCities,
                        rollingDays
                );
            }
        } catch (Exception ex) {
            log.warn("RollingShowMaintainer failed: {}", ex.getClass().getSimpleName());
        }
    }

    public MaintainResult maintainOnce() {
        if (!enabled || jdbcTemplate == null || !running.compareAndSet(false, true)) {
            return new MaintainResult(0, 0);
        }
        try {
            Instant now = clock.instant();
            int pruned = pruneUnbookedPastShows(now.minusSeconds(3600));
            int created = scheduleRollingWindow(now);
            if ((pruned > 0 || created > 0) && cacheService != null) {
                cacheService.evictCatalogCachesAfterCommit();
            }
            return new MaintainResult(pruned, created);
        } finally {
            running.set(false);
        }
    }

    int pruneUnbookedPastShows(Instant cutoff) {
        int deleted = jdbcTemplate.update(
                """
                DELETE FROM shows s
                WHERE s.start_at < ?
                  AND NOT EXISTS (SELECT 1 FROM bookings b WHERE b.show_id = s.id)
                """,
                Timestamp.from(cutoff)
        );
        return Math.max(0, deleted);
    }

    private int scheduleRollingWindow(Instant now) {
        if (targetCities.isEmpty() || showService == null) {
            return 0;
        }

        List<CityRef> cities = loadTargetCities();
        if (cities.isEmpty()) {
            return 0;
        }

        ZonedDateTime nowIst = now.atZone(DEFAULT_ZONE);
        LocalDate startDate = nowIst.toLocalDate();
        LocalDate endDate = startDate.plusDays(rollingDays - 1L);

        List<MovieRef> movies = jdbcTemplate.query(
                """
                SELECT id, duration_minutes, release_date
                FROM movies
                WHERE is_active = TRUE
                  AND (release_date IS NULL OR release_date <= ?)
                ORDER BY id ASC
                """,
                (rs, rowNum) -> {
                    Date rel = rs.getDate("release_date");
                    int dur = rs.getInt("duration_minutes");
                    return new MovieRef(
                            rs.getLong("id"),
                            dur > 0 ? dur : 130,
                            rel == null ? null : rel.toLocalDate()
                    );
                },
                Date.valueOf(endDate)
        );
        if (movies.isEmpty()) {
            return 0;
        }

        int createdCount = 0;
        for (CityRef city : cities) {
            ZoneId cityZone = safeZone(city.timezone());
            ZonedDateTime nowInCity = now.atZone(cityZone);

            List<ScreenCandidate> screens = loadActiveScreensWithSeats(city.id());
            if (screens.isEmpty()) {
                continue;
            }

            for (int dayOffset = 0; dayOffset < rollingDays; dayOffset++) {
                LocalDate targetDate = startDate.plusDays(dayOffset);
                for (MovieRef movie : movies) {
                    if (movie.releaseDate() != null && movie.releaseDate().isAfter(targetDate)) {
                        continue;
                    }
                    int existing = countScheduledFutureShows(movie.id(), city.id(), targetDate, cityZone);
                    if (existing >= showsPerMoviePerDay) {
                        continue;
                    }

                    List<Long> movieLangs = loadMovieLanguageIds(movie.id());
                    List<Long> movieFmts = loadMovieFormatIds(movie.id());
                    if (movieLangs.isEmpty() || movieFmts.isEmpty()) {
                        continue;
                    }

                    int needed = showsPerMoviePerDay - existing;
                    int addedForMovie = 0;
                    for (int slotIdx = 0; slotIdx < ROLLING_SLOTS.size() && addedForMovie < needed; slotIdx++) {
                        int offsetMinutes = (int) (((movie.id() * 5 + slotIdx * 3) % 4) * 5);
                        LocalTime slotTime = ROLLING_SLOTS.get(slotIdx).plusMinutes(offsetMinutes);
                        ZonedDateTime startZoned = ZonedDateTime.of(targetDate, slotTime, cityZone);
                        if (!startZoned.isAfter(nowInCity.plusMinutes(20))) {
                            continue;
                        }

                        if (tryCreateShow(movie, movieLangs, movieFmts, screens, startZoned, slotIdx + dayOffset)) {
                            addedForMovie++;
                            createdCount++;
                        }
                    }
                }
            }
        }
        return createdCount;
    }

    private boolean tryCreateShow(
            MovieRef movie,
            List<Long> movieLangs,
            List<Long> movieFmts,
            List<ScreenCandidate> screens,
            ZonedDateTime startZoned,
            int rotation
    ) {
        ZonedDateTime cleaningEnd = startZoned.plusMinutes(movie.durationMinutes() + ShowService.DEFAULT_BUFFER_MINUTES);
        int screenCount = screens.size();
        for (int i = 0; i < screenCount; i++) {
            ScreenCandidate screen = screens.get((rotation + i) % screenCount);
            Long compatibleFormat = firstCompatibleFormat(screen.formatIds(), movieFmts);
            if (compatibleFormat == null) {
                continue;
            }
            if (isScreenOccupied(screen.screenId(), startZoned.toInstant(), cleaningEnd.toInstant())) {
                continue;
            }
            Long languageId = movieLangs.get((rotation + i) % movieLangs.size());
            try {
                showService.createShow(null, new CreateShowRequest(
                        movie.id(),
                        screen.screenId(),
                        languageId,
                        compatibleFormat,
                        startZoned.toOffsetDateTime().toString(),
                        ShowService.DEFAULT_BUFFER_MINUTES,
                        basePrice
                ));
                return true;
            } catch (ConflictException ex) {
                // Slot just filled on this screen; try the next screen
            } catch (Exception ex) {
                log.debug("Skipped rolling show for movieId={}: {}", movie.id(), ex.getClass().getSimpleName());
            }
        }
        return false;
    }

    private List<CityRef> loadTargetCities() {
        Set<String> normalized = targetCities.stream()
                .map(c -> c.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        List<CityRef> all = jdbcTemplate.query(
                """
                SELECT DISTINCT c.id, c.name, COALESCE(MIN(t.timezone), 'Asia/Kolkata') AS timezone
                FROM cities c
                JOIN theaters t ON t.city_id = c.id AND t.is_active = TRUE
                GROUP BY c.id, c.name
                ORDER BY c.id ASC
                """,
                (rs, rowNum) -> new CityRef(rs.getLong("id"), rs.getString("name"), rs.getString("timezone"))
        );
        return all.stream()
                .filter(c -> c.name() != null && normalized.contains(c.name().trim().toLowerCase(Locale.ROOT)))
                .toList();
    }

    private List<ScreenCandidate> loadActiveScreensWithSeats(long cityId) {
        List<Long> screenIds = jdbcTemplate.queryForList(
                """
                SELECT sc.id
                FROM screens sc
                JOIN theaters t ON t.id = sc.theater_id
                WHERE t.city_id = ?
                  AND t.is_active = TRUE
                  AND EXISTS (SELECT 1 FROM seats st WHERE st.screen_id = sc.id AND st.is_active = TRUE)
                ORDER BY sc.id ASC
                """,
                Long.class,
                cityId
        );
        return screenIds.stream()
                .map(sid -> new ScreenCandidate(sid, loadScreenFormatIds(sid)))
                .filter(sc -> !sc.formatIds().isEmpty())
                .toList();
    }

    private int countScheduledFutureShows(long movieId, long cityId, LocalDate targetDate, ZoneId zone) {
        ZonedDateTime dayStart = targetDate.atStartOfDay(zone);
        ZonedDateTime dayEnd = targetDate.plusDays(1).atStartOfDay(zone);
        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM shows s
                JOIN screens sc ON sc.id = s.screen_id
                JOIN theaters t ON t.id = sc.theater_id
                WHERE s.movie_id = ?
                  AND t.city_id = ?
                  AND s.status = 'SCHEDULED'
                  AND s.start_at >= ?
                  AND s.start_at < ?
                """,
                Integer.class,
                movieId,
                cityId,
                Timestamp.from(dayStart.toInstant()),
                Timestamp.from(dayEnd.toInstant())
        );
        return count == null ? 0 : count;
    }

    private boolean isScreenOccupied(long screenId, Instant start, Instant cleaningEnd) {
        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM shows
                WHERE screen_id = ?
                  AND status = 'SCHEDULED'
                  AND start_at < ?
                  AND cleaning_end_at > ?
                """,
                Integer.class,
                screenId,
                Timestamp.from(cleaningEnd),
                Timestamp.from(start)
        );
        return count != null && count > 0;
    }

    private List<Long> loadMovieLanguageIds(long movieId) {
        return jdbcTemplate.queryForList(
                "SELECT language_id FROM movie_languages WHERE movie_id = ? ORDER BY language_id ASC",
                Long.class,
                movieId
        );
    }

    private List<Long> loadMovieFormatIds(long movieId) {
        return jdbcTemplate.queryForList(
                "SELECT format_id FROM movie_formats WHERE movie_id = ? ORDER BY format_id ASC",
                Long.class,
                movieId
        );
    }

    private List<Long> loadScreenFormatIds(long screenId) {
        return jdbcTemplate.queryForList(
                "SELECT format_id FROM screen_formats WHERE screen_id = ? ORDER BY format_id ASC",
                Long.class,
                screenId
        );
    }

    private static Long firstCompatibleFormat(List<Long> screenFmts, List<Long> movieFmts) {
        for (Long fmt : movieFmts) {
            if (screenFmts.contains(fmt)) {
                return fmt;
            }
        }
        return null;
    }

    private static ZoneId safeZone(String tz) {
        if (tz == null || tz.isBlank()) {
            return DEFAULT_ZONE;
        }
        try {
            return ZoneId.of(tz.trim());
        } catch (Exception ex) {
            return DEFAULT_ZONE;
        }
    }

    private static List<String> parseCities(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of("Mumbai");
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public record MaintainResult(int prunedShows, int createdShows) {
    }

    private record CityRef(long id, String name, String timezone) {
    }

    private record MovieRef(long id, int durationMinutes, LocalDate releaseDate) {
    }

    private record ScreenCandidate(long screenId, List<Long> formatIds) {
    }
}
