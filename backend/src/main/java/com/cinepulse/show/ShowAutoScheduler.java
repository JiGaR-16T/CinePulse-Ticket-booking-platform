package com.cinepulse.show;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.catalog.Format;
import com.cinepulse.catalog.FormatRepository;
import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.MovieFormatRepository;
import com.cinepulse.catalog.MovieLanguageRepository;
import com.cinepulse.catalog.MovieRepository;
import com.cinepulse.catalog.Screen;
import com.cinepulse.catalog.ScreenFormatRepository;
import com.cinepulse.catalog.ScreenRepository;
import com.cinepulse.catalog.Theater;
import com.cinepulse.catalog.TheaterRepository;
import com.cinepulse.common.ConflictException;
import com.cinepulse.config.AppProperties;
import com.cinepulse.show.ShowDtos.CreateShowRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Idempotently schedules 4-6 showtimes per screen per day across the configured advance booking
 * window (default 15 days including today) using {@link ShowService} rules and deterministic offsets.
 */
@Service
@Profile("!foundation-smoke")
public class ShowAutoScheduler {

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

    private final ShowService showService;
    private final TheaterRepository theaterRepository;
    private final ScreenRepository screenRepository;
    private final MovieRepository movieRepository;
    private final MovieLanguageRepository movieLanguageRepository;
    private final MovieFormatRepository movieFormatRepository;
    private final ScreenFormatRepository screenFormatRepository;
    private final FormatRepository formatRepository;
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
                null, null, null, clock, enabled, "FULL");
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
        this.cacheService = cacheService;
        this.appProperties = appProperties;
        this.clock = clock;
        this.enabled = enabled;
        this.density = density == null ? "FULL" : density.trim().toUpperCase(Locale.ROOT);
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
        if (createdCount > 0 && cacheService != null) {
            cacheService.evictCatalogCachesAfterCommit();
        }
        return createdCount;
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
