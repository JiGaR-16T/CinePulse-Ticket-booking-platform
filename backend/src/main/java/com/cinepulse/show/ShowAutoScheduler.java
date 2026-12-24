package com.cinepulse.show;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.catalog.Format;
import com.cinepulse.catalog.FormatRepository;
import com.cinepulse.catalog.Language;
import com.cinepulse.catalog.LanguageRepository;
import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.MovieCatalogChangedEvent;
import com.cinepulse.catalog.MovieFormat;
import com.cinepulse.catalog.MovieFormatId;
import com.cinepulse.catalog.MovieFormatRepository;
import com.cinepulse.catalog.MovieLanguage;
import com.cinepulse.catalog.MovieLanguageId;
import com.cinepulse.catalog.MovieLanguageRepository;
import com.cinepulse.catalog.MovieRepository;
import com.cinepulse.catalog.Screen;
import com.cinepulse.catalog.ScreenFormat;
import com.cinepulse.catalog.ScreenFormatRepository;
import com.cinepulse.catalog.ScreenRepository;
import com.cinepulse.catalog.Seat;
import com.cinepulse.catalog.SeatRepository;
import com.cinepulse.catalog.Theater;
import com.cinepulse.catalog.TheaterRepository;
import com.cinepulse.common.ConflictException;
import com.cinepulse.config.AppProperties;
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
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Idempotently schedules 4-6 showtimes per screen per day AND guarantees every active movie
 * has at least 5 upcoming shows per day in every active city across the advance booking window.
 */
@Service
@Profile("!foundation-smoke")
public class ShowAutoScheduler {

    public static final int SHOWS_PER_DAY_TARGET = 6;

    private static final Logger log = LoggerFactory.getLogger(ShowAutoScheduler.class);
    private static final List<LocalTime> FULL_WEEKDAY_SLOTS = List.of(
            LocalTime.of(9, 30),
            LocalTime.of(12, 30),
            LocalTime.of(15, 30),
            LocalTime.of(18, 30),
            LocalTime.of(21, 30)
    );
    private static final List<LocalTime> FULL_WEEKEND_SLOTS = List.of(
            LocalTime.of(9, 15),
            LocalTime.of(12, 15),
            LocalTime.of(15, 15),
            LocalTime.of(18, 15),
            LocalTime.of(21, 15),
            LocalTime.of(23, 30)
    );
    private static final List<LocalTime> LIGHT_SLOTS = List.of(
            LocalTime.of(10, 0),
            LocalTime.of(13, 30),
            LocalTime.of(17, 30),
            LocalTime.of(21, 0)
    );
    private static final List<LocalTime> DAILY_FIVE_SLOTS = List.of(
            LocalTime.of(9, 0),
            LocalTime.of(11, 45),
            LocalTime.of(14, 30),
            LocalTime.of(17, 15),
            LocalTime.of(20, 0),
            LocalTime.of(22, 45),
            LocalTime.of(23, 30)
    );

    private final ShowService showService;
    private final TheaterRepository theaterRepository;
    private final ScreenRepository screenRepository;
    private final MovieRepository movieRepository;
    private final MovieLanguageRepository movieLanguageRepository;
    private final MovieFormatRepository movieFormatRepository;
    private final ScreenFormatRepository screenFormatRepository;
    private final FormatRepository formatRepository;
    private final LanguageRepository languageRepository;
    private final SeatRepository seatRepository;
    private final JdbcTemplate jdbcTemplate;
    private final CatalogCacheService cacheService;
    private final AppProperties appProperties;
    private final Clock clock;
    private final boolean enabled;
    private final String density;

    public ShowAutoScheduler(
            ShowService showService,
            TheaterRepository theaterRepository,
            ScreenRepository screenRepository,
            MovieRepository movieRepository,
            MovieLanguageRepository movieLanguageRepository,
            MovieFormatRepository movieFormatRepository,
            ScreenFormatRepository screenFormatRepository,
            Clock clock,
            boolean enabled
    ) {
        this(showService, theaterRepository, screenRepository, movieRepository,
                movieLanguageRepository, movieFormatRepository, screenFormatRepository,
                null, null, null, null, null, null, clock, enabled, "FULL");
    }

    @Autowired
    public ShowAutoScheduler(
            ShowService showService,
            TheaterRepository theaterRepository,
            ScreenRepository screenRepository,
            MovieRepository movieRepository,
            MovieLanguageRepository movieLanguageRepository,
            MovieFormatRepository movieFormatRepository,
            ScreenFormatRepository screenFormatRepository,
            FormatRepository formatRepository,
            LanguageRepository languageRepository,
            SeatRepository seatRepository,
            JdbcTemplate jdbcTemplate,
            CatalogCacheService cacheService,
            AppProperties appProperties,
            Clock clock,
            @Value("${cinepulse.show.auto-schedule-enabled:true}") boolean enabled,
            @Value("${cinepulse.demo.density:FULL}") String density
    ) {
        this.showService = showService;
        this.theaterRepository = theaterRepository;
        this.screenRepository = screenRepository;
        this.movieRepository = movieRepository;
        this.movieLanguageRepository = movieLanguageRepository;
        this.movieFormatRepository = movieFormatRepository;
        this.screenFormatRepository = screenFormatRepository;
        this.formatRepository = formatRepository;
        this.languageRepository = languageRepository;
        this.seatRepository = seatRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.cacheService = cacheService;
        this.appProperties = appProperties;
        this.clock = clock;
        this.enabled = enabled;
        this.density = density == null ? "FULL" : density.trim().toUpperCase(Locale.ROOT);
    }

    @Order(10)
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!enabled || jdbcTemplate == null) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                int created = ensureFiveShowsPerDayForAllMovies(null);
                if (created > 0) {
                    log.info("ShowAutoScheduler startup backfill created {} shows so every active movie has {} shows/day",
                            created, SHOWS_PER_DAY_TARGET);
                }
            } catch (Exception ex) {
                log.warn("ShowAutoScheduler startup backfill failed: {}", ex.getMessage());
            }
        });
    }

    @Scheduled(fixedDelayString = "${cinepulse.show.ensure-shows-delay-ms:3600000}", initialDelay = 300000)
    public void periodicEnsureFiveShowsPerDay() {
        if (!enabled || jdbcTemplate == null) {
            return;
        }
        try {
            int created = ensureFiveShowsPerDayForAllMovies(null);
            if (created > 0) {
                log.info("ShowAutoScheduler periodic check created {} shows", created);
            }
        } catch (Exception ex) {
            log.warn("ShowAutoScheduler periodic check failed: {}", ex.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMovieCatalogChanged(MovieCatalogChangedEvent event) {
        if (!enabled || event == null || event.movieId() == null) {
            return;
        }
        movieRepository.findById(event.movieId())
                .filter(Movie::isActive)
                .ifPresent(movie -> {
                    int created = ensureFiveShowsPerDayForMovie(movie, event.actorUserId());
                    if (created > 0) {
                        log.info("Scheduled {} upcoming shows for movie {} (id={})",
                                created, movie.getTitle(), movie.getId());
                    }
                });
    }

    @Scheduled(cron = "${cinepulse.show.auto-schedule-cron:0 15 3 * * *}")
    public void scheduledAutoSchedule() {
        if (!enabled) {
            return;
        }
        int created = autoScheduleWindow(null);
        if (created > 0) {
            log.info("ShowAutoScheduler created {} new upcoming shows", created);
        }
    }

    public int autoScheduleNext7Days(Long actorUserId) {
        return autoScheduleWindow(actorUserId);
    }

    public int autoScheduleWindow(Long actorUserId) {
        List<Movie> activeMovies = movieRepository.findAll().stream()
                .filter(Movie::isActive)
                .toList();
        if (activeMovies.isEmpty()) {
            return 0;
        }

        List<Theater> theaters = theaterRepository.findAll().stream()
                .filter(Theater::isActive)
                .toList();
        if (theaters.isEmpty()) {
            return 0;
        }

        int windowDays = appProperties != null ? Math.max(1, appProperties.booking().effectiveAdvanceBookingDays()) : 15;
        boolean lightMode = "LIGHT".equals(density);
        Map<Long, String> formatCodesById = formatRepository == null
                ? Map.of()
                : formatRepository.findAll().stream()
                .collect(Collectors.toMap(Format::getId, Format::getCode, (a, b) -> a));

        int createdCount = 0;
        ZonedDateTime nowUtc = ZonedDateTime.now(clock);

        for (Theater theater : theaters) {
            ZoneId zone = ZoneId.of(theater.getTimezone());
            LocalDate today = LocalDate.now(clock.withZone(zone));
            List<Screen> screens = screenRepository.findByTheaterIdOrderByIdAsc(theater.getId());

            for (Screen screen : screens) {
                List<Long> screenFormatIds = screenFormatRepository.findByIdScreenId(screen.getId()).stream()
                        .map(sf -> sf.getId().getFormatId())
                        .sorted()
                        .toList();
                if (screenFormatIds.isEmpty()) continue;
                Set<Long> screenFormatSet = Set.copyOf(screenFormatIds);

                for (int dayOffset = 0; dayOffset < windowDays; dayOffset++) {
                    LocalDate targetDate = today.plusDays(dayOffset);
                    boolean isWeekend = targetDate.getDayOfWeek() == DayOfWeek.FRIDAY
                            || targetDate.getDayOfWeek() == DayOfWeek.SATURDAY
                            || targetDate.getDayOfWeek() == DayOfWeek.SUNDAY;
                    List<LocalTime> slots = lightMode
                            ? LIGHT_SLOTS
                            : (isWeekend ? FULL_WEEKEND_SLOTS : FULL_WEEKDAY_SLOTS);

                    for (int slotIdx = 0; slotIdx < slots.size(); slotIdx++) {
                        int movieIdx = (int) ((screen.getId() + dayOffset * 3L + slotIdx) % activeMovies.size());
                        Movie movie = activeMovies.get(movieIdx);

                        List<Long> compatibleFormats = movieFormatRepository.findByIdMovieId(movie.getId()).stream()
                                .map(mf -> mf.getId().getFormatId())
                                .filter(screenFormatSet::contains)
                                .sorted()
                                .toList();
                        List<Long> movieLanguages = movieLanguageRepository.findByIdMovieId(movie.getId()).stream()
                                .map(ml -> ml.getId().getLanguageId())
                                .sorted()
                                .toList();
                        if (compatibleFormats.isEmpty() || movieLanguages.isEmpty()) {
                            continue;
                        }

                        Long formatId = compatibleFormats.get((slotIdx + dayOffset) % compatibleFormats.size());
                        Long languageId = movieLanguages.get((int) ((theater.getId() + slotIdx) % movieLanguages.size()));

                        int deterministicOffsetMins = (int) (((theater.getId() * 7 + movie.getId() * 3) % 4) * 5);
                        LocalTime slotTime = slots.get(slotIdx).plusMinutes(deterministicOffsetMins);
                        ZonedDateTime startZoned = ZonedDateTime.of(targetDate, slotTime, zone);
                        if (!startZoned.isAfter(nowUtc.plusMinutes(15))) {
                            continue;
                        }

                        BigDecimal basePrice = computeBasePrice(
                                formatCodesById.getOrDefault(formatId, "2D"),
                                slotTime,
                                isWeekend
                        );

                        try {
                            showService.createShow(actorUserId, new CreateShowRequest(
                                    movie.getId(),
                                    screen.getId(),
                                    languageId,
                                    formatId,
                                    startZoned.toOffsetDateTime().toString(),
                                    ShowService.DEFAULT_BUFFER_MINUTES,
                                    basePrice
                            ));
                            createdCount++;
                        } catch (ConflictException ex) {
                            // Slot already occupied or overlapping -> idempotent skip
                        } catch (Exception ex) {
                            log.debug("Skipped auto-schedule slot for screen {}: {}", screen.getId(), ex.getMessage());
                        }
                    }
                }
            }
        }
        if (jdbcTemplate != null) {
            createdCount += ensureFiveShowsPerDayForAllMovies(actorUserId);
        } else if (createdCount > 0 && cacheService != null) {
            cacheService.evictCatalogCachesAfterCommit();
        }
        return createdCount;
    }

    /**
     * On-demand self-healing: ensures a movie has up to {@link #SHOWS_PER_DAY_TARGET} (6) shows
     * in {@code cityId} on {@code dateStr} if the movie is active, released by that date, and
     * within the advance booking window. Prevents "No shows scheduled" even after server sleep or midnight rollover.
     */
    public void ensureShowsForMovieInCityOnDate(long movieId, long cityId, String dateStr) {
        if (!enabled || jdbcTemplate == null || dateStr == null || movieId <= 0 || cityId <= 0) {
            return;
        }
        LocalDate targetDate;
        try {
            targetDate = LocalDate.parse(dateStr.trim());
        } catch (Exception ex) {
            return;
        }
        Movie movie = movieRepository.findById(movieId).orElse(null);
        if (movie == null || !movie.isActive()) {
            return;
        }
        if (movie.getReleaseDate() != null && targetDate.isBefore(movie.getReleaseDate())) {
            return;
        }

        List<TheaterRow> cityTheaters = loadActiveTheatersByCity().get(cityId);
        if (cityTheaters == null || cityTheaters.isEmpty()) {
            return;
        }
        ZoneId zone = ZoneId.of(cityTheaters.getFirst().timezone());
        LocalDate today = LocalDate.now(clock.withZone(zone));
        int windowDays = appProperties != null ? Math.max(1, appProperties.booking().effectiveAdvanceBookingDays()) : 15;
        if (targetDate.isBefore(today) || targetDate.isAfter(today.plusDays(windowDays - 1L))) {
            return;
        }

        int currentCount = loadMovieShowCountsByCityAndDate(movieId)
                .getOrDefault(new CityDateKey(cityId, targetDate), 0);
        if (currentCount >= SHOWS_PER_DAY_TARGET) {
            return;
        }

        List<Long> movieFormats = ensureMovieHasFormat(movie);
        List<Long> movieLanguages = ensureMovieHasLanguage(movie);
        if (movieFormats.isEmpty() || movieLanguages.isEmpty()) {
            return;
        }

        Map<Long, String> formatCodesById = formatRepository == null
                ? Map.of()
                : formatRepository.findAll().stream()
                .collect(Collectors.toMap(Format::getId, Format::getCode, (a, b) -> a));
        ZonedDateTime nowUtc = ZonedDateTime.now(clock);
        boolean isWeekend = targetDate.getDayOfWeek() == DayOfWeek.FRIDAY
                || targetDate.getDayOfWeek() == DayOfWeek.SATURDAY
                || targetDate.getDayOfWeek() == DayOfWeek.SUNDAY;
        int dayOffset = (int) java.time.temporal.ChronoUnit.DAYS.between(today, targetDate);

        int created = 0;
        for (int slotIdx = 0; slotIdx < DAILY_FIVE_SLOTS.size() && currentCount < SHOWS_PER_DAY_TARGET; slotIdx++) {
            int deterministicOffsetMins = (int) (((cityId * 5 + movie.getId() * 3 + slotIdx) % 4) * 5);
            LocalTime slotTime = DAILY_FIVE_SLOTS.get(slotIdx).plusMinutes(deterministicOffsetMins);
            ZonedDateTime startZoned = ZonedDateTime.of(targetDate, slotTime, zone);
            if (!startZoned.isAfter(nowUtc.plusMinutes(15))) {
                continue;
            }
            if (tryScheduleInCityAtSlot(
                    movie, null, cityTheaters, movieFormats, movieLanguages,
                    formatCodesById, startZoned, slotTime, isWeekend, slotIdx, dayOffset
            )) {
                currentCount++;
                created++;
            }
        }
        if (created > 0 && cacheService != null) {
            cacheService.evictCatalogCachesAfterCommit();
        }
    }

    /**
     * Ensures every active movie has at least {@link #SHOWS_PER_DAY_TARGET} (6) scheduled shows
     * per day in every active city across the advance booking window.
     */
    public synchronized int ensureFiveShowsPerDayForAllMovies(Long actorUserId) {
        List<Movie> activeMovies = movieRepository.findAll().stream()
                .filter(Movie::isActive)
                .toList();
        if (activeMovies.isEmpty()) {
            return 0;
        }
        int totalCreated = 0;
        for (Movie movie : activeMovies) {
            totalCreated += ensureFiveShowsPerDayForMovieInternal(movie, actorUserId, false);
        }
        if (totalCreated > 0 && cacheService != null) {
            cacheService.evictCatalogCachesAfterCommit();
        }
        return totalCreated;
    }

    /**
     * Ensures the given active movie has at least {@link #SHOWS_PER_DAY_TARGET} (5) scheduled shows
     * per day in every active city across the advance booking window.
     */
    public int ensureFiveShowsPerDayForMovie(Movie movie, Long actorUserId) {
        if (movie == null || !movie.isActive()) {
            return 0;
        }
        int created = ensureFiveShowsPerDayForMovieInternal(movie, actorUserId, true);
        return created;
    }

    private int ensureFiveShowsPerDayForMovieInternal(Movie movie, Long actorUserId, boolean evictCache) {
        Map<Long, List<TheaterRow>> theatersByCity = loadActiveTheatersByCity();
        if (theatersByCity.isEmpty()) {
            return 0;
        }

        List<Long> movieFormats = ensureMovieHasFormat(movie);
        List<Long> movieLanguages = ensureMovieHasLanguage(movie);
        if (movieFormats.isEmpty() || movieLanguages.isEmpty()) {
            return 0;
        }

        Map<Long, String> formatCodesById = formatRepository == null
                ? Map.of()
                : formatRepository.findAll().stream()
                .collect(Collectors.toMap(Format::getId, Format::getCode, (a, b) -> a));

        int windowDays = appProperties != null ? Math.max(1, appProperties.booking().effectiveAdvanceBookingDays()) : 15;
        ZonedDateTime nowUtc = ZonedDateTime.now(clock);
        Map<CityDateKey, Integer> existingCounts = loadMovieShowCountsByCityAndDate(movie.getId());
        int createdCount = 0;

        for (Map.Entry<Long, List<TheaterRow>> cityEntry : theatersByCity.entrySet()) {
            Long cityId = cityEntry.getKey();
            List<TheaterRow> cityTheaters = cityEntry.getValue();
            ZoneId zone = ZoneId.of(cityTheaters.getFirst().timezone());
            LocalDate today = LocalDate.now(clock.withZone(zone));

            for (int dayOffset = 0; dayOffset < windowDays; dayOffset++) {
                LocalDate targetDate = today.plusDays(dayOffset);
                if (movie.getReleaseDate() != null && targetDate.isBefore(movie.getReleaseDate())) {
                    continue;
                }
                int currentCount = existingCounts.getOrDefault(new CityDateKey(cityId, targetDate), 0);
                if (currentCount >= SHOWS_PER_DAY_TARGET) {
                    continue;
                }

                boolean isWeekend = targetDate.getDayOfWeek() == DayOfWeek.FRIDAY
                        || targetDate.getDayOfWeek() == DayOfWeek.SATURDAY
                        || targetDate.getDayOfWeek() == DayOfWeek.SUNDAY;

                for (int slotIdx = 0; slotIdx < DAILY_FIVE_SLOTS.size() && currentCount < SHOWS_PER_DAY_TARGET; slotIdx++) {
                    int deterministicOffsetMins = (int) (((cityId * 5 + movie.getId() * 3 + slotIdx) % 4) * 5);
                    LocalTime slotTime = DAILY_FIVE_SLOTS.get(slotIdx).plusMinutes(deterministicOffsetMins);
                    ZonedDateTime startZoned = ZonedDateTime.of(targetDate, slotTime, zone);
                    if (!startZoned.isAfter(nowUtc.plusMinutes(15))) {
                        continue;
                    }

                    boolean scheduled = tryScheduleInCityAtSlot(
                            movie, actorUserId, cityTheaters, movieFormats, movieLanguages,
                            formatCodesById, startZoned, slotTime, isWeekend, slotIdx, dayOffset
                    );
                    if (scheduled) {
                        currentCount++;
                        createdCount++;
                    }
                }
            }
        }

        if (evictCache && createdCount > 0 && cacheService != null) {
            cacheService.evictCatalogCachesAfterCommit();
        }
        return createdCount;
    }

    private boolean tryScheduleInCityAtSlot(
            Movie movie,
            Long actorUserId,
            List<TheaterRow> cityTheaters,
            List<Long> movieFormats,
            List<Long> movieLanguages,
            Map<Long, String> formatCodesById,
            ZonedDateTime startZoned,
            LocalTime slotTime,
            boolean isWeekend,
            int slotIdx,
            int dayOffset
    ) {
        int durationMins = movie.getDurationMinutes() != null && movie.getDurationMinutes() > 0
                ? movie.getDurationMinutes()
                : 130;
        ZonedDateTime cleanEndZoned = startZoned.plusMinutes(durationMins + ShowService.DEFAULT_BUFFER_MINUTES);
        Set<Long> occupiedScreens = loadOccupiedScreenIds(cityTheaters.getFirst().cityId(), startZoned, cleanEndZoned);

        int theaterCount = cityTheaters.size();
        for (int tOffset = 0; tOffset < theaterCount; tOffset++) {
            TheaterRow theater = cityTheaters.get((slotIdx + dayOffset + tOffset) % theaterCount);
            List<Screen> screens = screenRepository.findByTheaterIdOrderByIdAsc(theater.theaterId());
            for (Screen screen : screens) {
                if (occupiedScreens.contains(screen.getId())) {
                    continue;
                }
                List<Long> compatibleFormats = screenFormatRepository.findByIdScreenId(screen.getId()).stream()
                        .map(sf -> sf.getId().getFormatId())
                        .filter(movieFormats::contains)
                        .sorted()
                        .toList();
                if (compatibleFormats.isEmpty()) {
                    continue;
                }
                Long formatId = compatibleFormats.get((slotIdx + dayOffset) % compatibleFormats.size());
                Long languageId = movieLanguages.get((int) ((theater.theaterId() + slotIdx) % movieLanguages.size()));
                BigDecimal basePrice = computeBasePrice(
                        formatCodesById.getOrDefault(formatId, "2D"),
                        slotTime,
                        isWeekend
                );
                try {
                    showService.createShow(actorUserId, new CreateShowRequest(
                            movie.getId(),
                            screen.getId(),
                            languageId,
                            formatId,
                            startZoned.toOffsetDateTime().toString(),
                            ShowService.DEFAULT_BUFFER_MINUTES,
                            basePrice
                    ));
                    return true;
                } catch (ConflictException ex) {
                    // Screen occupied at this slot -> try next screen
                } catch (Exception ex) {
                    log.debug("Skipped slot for movie {} on screen {}: {}", movie.getId(), screen.getId(), ex.getMessage());
                }
            }
        }

        // All existing screens in this city are occupied at this slot; provision an overflow screen
        Screen overflow = provisionOverflowScreen(cityTheaters, movieFormats);
        if (overflow == null) {
            return false;
        }
        Long formatId = movieFormats.getFirst();
        Long languageId = movieLanguages.get(slotIdx % movieLanguages.size());
        BigDecimal basePrice = computeBasePrice(formatCodesById.getOrDefault(formatId, "2D"), slotTime, isWeekend);
        try {
            showService.createShow(actorUserId, new CreateShowRequest(
                    movie.getId(),
                    overflow.getId(),
                    languageId,
                    formatId,
                    startZoned.toOffsetDateTime().toString(),
                    ShowService.DEFAULT_BUFFER_MINUTES,
                    basePrice
            ));
            return true;
        } catch (Exception ex) {
            log.debug("Failed to schedule on overflow screen {}: {}", overflow.getId(), ex.getMessage());
            return false;
        }
    }

    private Screen provisionOverflowScreen(List<TheaterRow> cityTheaters, List<Long> requiredFormatIds) {
        if (seatRepository == null || formatRepository == null) {
            return null;
        }
        TheaterRow bestTheater = null;
        List<Screen> bestScreens = List.of();
        for (TheaterRow tr : cityTheaters) {
            List<Screen> screens = screenRepository.findByTheaterIdOrderByIdAsc(tr.theaterId());
            if (screens.isEmpty()) {
                continue;
            }
            if (bestTheater == null || screens.size() < bestScreens.size()) {
                bestTheater = tr;
                bestScreens = screens;
            }
        }
        if (bestTheater == null || bestScreens.isEmpty()) {
            return null;
        }

        Theater theaterEntity = theaterRepository.findById(bestTheater.theaterId()).orElse(null);
        if (theaterEntity == null) {
            return null;
        }

        Screen template = bestScreens.getFirst();
        List<Seat> templateSeats = seatRepository.findActiveWithCategoryByScreenId(template.getId());
        if (templateSeats.isEmpty()) {
            return null;
        }

        Set<String> existingNames = bestScreens.stream()
                .map(s -> s.getName() == null ? "" : s.getName().trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        int idx = bestScreens.size() + 1;
        String newName = "Audi " + idx;
        while (existingNames.contains(newName.toLowerCase(Locale.ROOT))) {
            idx++;
            newName = "Audi " + idx;
        }
        Screen created = screenRepository.saveAndFlush(
                new Screen(theaterEntity, newName, templateSeats.size(),
                        template.getSoundType() != null ? template.getSoundType() : "Dolby Atmos")
        );

        List<Seat> clonedSeats = new ArrayList<>(templateSeats.size());
        for (Seat s : templateSeats) {
            clonedSeats.add(new Seat(
                    created,
                    s.getSeatCategory(),
                    s.getSeatNumber(),
                    s.getSeatRow(),
                    s.getSeatCol(),
                    true
            ));
        }
        seatRepository.saveAllAndFlush(clonedSeats);

        for (Long fmtId : requiredFormatIds) {
            formatRepository.findById(fmtId).ifPresent(fmt ->
                    screenFormatRepository.saveAndFlush(new ScreenFormat(created, fmt))
            );
        }
        return created;
    }

    private List<Long> ensureMovieHasFormat(Movie movie) {
        List<Long> formats = movieFormatRepository.findByIdMovieId(movie.getId()).stream()
                .map(mf -> mf.getId().getFormatId())
                .sorted()
                .toList();
        if (!formats.isEmpty() || formatRepository == null) {
            return formats;
        }
        Format fallback = formatRepository.findAll().stream()
                .filter(f -> "2D".equalsIgnoreCase(f.getCode()))
                .findFirst()
                .orElseGet(() -> formatRepository.findAll().stream().findFirst().orElse(null));
        if (fallback == null) {
            return List.of();
        }
        movieFormatRepository.saveAndFlush(new MovieFormat(movie, fallback));
        return List.of(fallback.getId());
    }

    private List<Long> ensureMovieHasLanguage(Movie movie) {
        List<Long> languages = movieLanguageRepository.findByIdMovieId(movie.getId()).stream()
                .map(ml -> ml.getId().getLanguageId())
                .sorted()
                .toList();
        if (!languages.isEmpty() || languageRepository == null) {
            return languages;
        }
        Language fallback = languageRepository.findAll().stream()
                .filter(l -> "Hindi".equalsIgnoreCase(l.getName()) || "English".equalsIgnoreCase(l.getName()))
                .findFirst()
                .orElseGet(() -> languageRepository.findAll().stream().findFirst().orElse(null));
        if (fallback == null) {
            return List.of();
        }
        movieLanguageRepository.saveAndFlush(new MovieLanguage(movie, fallback));
        return List.of(fallback.getId());
    }

    private Set<Long> loadOccupiedScreenIds(long cityId, ZonedDateTime startZoned, ZonedDateTime cleanEndZoned) {
        if (jdbcTemplate == null) {
            return Set.of();
        }
        String sql = """
                SELECT DISTINCT sh.screen_id
                FROM public.shows sh
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                WHERE t.city_id = ?
                  AND t.is_active = TRUE
                  AND sh.status = 'SCHEDULED'
                  AND tstzrange(sh.start_at, sh.cleaning_end_at, '[)')
                      && tstzrange(?::timestamptz, ?::timestamptz, '[)')
                """;
        List<Long> ids = jdbcTemplate.queryForList(
                sql,
                Long.class,
                cityId,
                startZoned.toOffsetDateTime().toString(),
                cleanEndZoned.toOffsetDateTime().toString()
        );
        return ids == null ? Set.of() : Set.copyOf(ids);
    }

    private Map<Long, List<TheaterRow>> loadActiveTheatersByCity() {
        if (jdbcTemplate == null) {
            return Map.of();
        }
        List<TheaterRow> rows = jdbcTemplate.query(
                "SELECT id, city_id, timezone FROM public.theaters WHERE is_active = TRUE ORDER BY city_id ASC, id ASC",
                (rs, rowNum) -> new TheaterRow(rs.getLong("id"), rs.getLong("city_id"), rs.getString("timezone"))
        );
        Map<Long, List<TheaterRow>> byCity = new LinkedHashMap<>();
        for (TheaterRow row : rows) {
            byCity.computeIfAbsent(row.cityId(), ignored -> new ArrayList<>()).add(row);
        }
        return byCity;
    }

    private Map<CityDateKey, Integer> loadMovieShowCountsByCityAndDate(Long movieId) {
        if (jdbcTemplate == null) {
            return Map.of();
        }
        String sql = """
                SELECT t.city_id,
                       (sh.start_at AT TIME ZONE t.timezone)::date AS local_date,
                       COUNT(*) AS cnt
                FROM public.shows sh
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                WHERE sh.movie_id = ?
                  AND sh.status = 'SCHEDULED'
                  AND sh.start_at > NOW()
                  AND t.is_active = TRUE
                GROUP BY t.city_id, (sh.start_at AT TIME ZONE t.timezone)::date
                """;
        Map<CityDateKey, Integer> map = new HashMap<>();
        jdbcTemplate.query(sql, rs -> {
            long cityId = rs.getLong("city_id");
            Date sqlDate = rs.getDate("local_date");
            int cnt = rs.getInt("cnt");
            if (sqlDate != null) {
                map.put(new CityDateKey(cityId, sqlDate.toLocalDate()), cnt);
            }
        }, movieId);
        return map;
    }

    private record TheaterRow(long theaterId, long cityId, String timezone) {
    }

    private record CityDateKey(long cityId, LocalDate date) {
    }

    private static BigDecimal computeBasePrice(String formatCode, LocalTime slotTime, boolean isWeekend) {
        BigDecimal base = slotTime.getHour() >= 17 ? new BigDecimal("260.00") : new BigDecimal("220.00");
        if (isWeekend) {
            base = base.add(new BigDecimal("30.00"));
        }
        String upper = formatCode == null ? "2D" : formatCode.toUpperCase(Locale.ROOT);
        if (upper.contains("4DX")) {
            return base.add(new BigDecimal("220.00"));
        }
        if (upper.contains("IMAX")) {
            return base.add(new BigDecimal("180.00"));
        }
        if (upper.contains("3D")) {
            return base.add(new BigDecimal("70.00"));
        }
        return base;
    }
}
