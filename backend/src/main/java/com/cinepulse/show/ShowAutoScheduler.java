package com.cinepulse.show;

import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.MovieFormat;
import com.cinepulse.catalog.MovieFormatRepository;
import com.cinepulse.catalog.MovieLanguage;
import com.cinepulse.catalog.MovieLanguageRepository;
import com.cinepulse.catalog.MovieRepository;
import com.cinepulse.catalog.Screen;
import com.cinepulse.catalog.ScreenFormat;
import com.cinepulse.catalog.ScreenFormatRepository;
import com.cinepulse.catalog.ScreenRepository;
import com.cinepulse.catalog.Theater;
import com.cinepulse.catalog.TheaterRepository;
import com.cinepulse.common.ConflictException;
import com.cinepulse.show.ShowDtos.CreateShowRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Idempotently schedules 4 showtimes per day across the next 7 days for active screens and
 * compatible active movies using {@link ShowService} rules.
 */
@Service
@Profile("!foundation-smoke")
public class ShowAutoScheduler {

    private static final Logger log = LoggerFactory.getLogger(ShowAutoScheduler.class);
    private static final List<LocalTime> SLOT_TIMES = List.of(
            LocalTime.of(10, 0),
            LocalTime.of(13, 30),
            LocalTime.of(17, 0),
            LocalTime.of(20, 30)
    );
    private static final int MAX_NEW_SHOWS_PER_RUN = 250;

    private final ShowService showService;
    private final TheaterRepository theaterRepository;
    private final ScreenRepository screenRepository;
    private final MovieRepository movieRepository;
    private final MovieLanguageRepository movieLanguageRepository;
    private final MovieFormatRepository movieFormatRepository;
    private final ScreenFormatRepository screenFormatRepository;
    private final Clock clock;
    private final boolean enabled;

    public ShowAutoScheduler(
            ShowService showService,
            TheaterRepository theaterRepository,
            ScreenRepository screenRepository,
            MovieRepository movieRepository,
            MovieLanguageRepository movieLanguageRepository,
            MovieFormatRepository movieFormatRepository,
            ScreenFormatRepository screenFormatRepository,
            Clock clock,
            @Value("${cinepulse.show.auto-schedule-enabled:true}") boolean enabled
    ) {
        this.showService = showService;
        this.theaterRepository = theaterRepository;
        this.screenRepository = screenRepository;
        this.movieRepository = movieRepository;
        this.movieLanguageRepository = movieLanguageRepository;
        this.movieFormatRepository = movieFormatRepository;
        this.screenFormatRepository = screenFormatRepository;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${cinepulse.show.auto-schedule-cron:0 15 3 * * *}")
    public void scheduledAutoSchedule() {
        if (!enabled) {
            return;
        }
        int created = autoScheduleNext7Days(null);
        if (created > 0) {
            log.info("ShowAutoScheduler created {} new upcoming shows", created);
        }
    }

    public int autoScheduleNext7Days(Long actorUserId) {
        List<Movie> activeMovies = movieRepository.findAll().stream()
                .filter(Movie::isActive)
                .toList();
        if (activeMovies.isEmpty()) {
            return 0;
        }

        List<Theater> theaters = theaterRepository.findAll().stream()
                .filter(Theater::isActive)
                .toList();

        int createdCount = 0;
        for (Theater theater : theaters) {
            ZoneId zone = ZoneId.of(theater.getTimezone());
            LocalDate today = LocalDate.now(clock.withZone(zone));
            List<Screen> screens = screenRepository.findByTheaterIdOrderByIdAsc(theater.getId());

            for (Screen screen : screens) {
                Set<Long> screenFormatIds = screenFormatRepository.findByIdScreenId(screen.getId()).stream()
                        .map(sf -> sf.getId().getFormatId())
                        .collect(Collectors.toSet());
                if (screenFormatIds.isEmpty()) continue;

                for (int dayOffset = 1; dayOffset <= 7; dayOffset++) {
                    LocalDate targetDate = today.plusDays(dayOffset);
                    for (int slotIdx = 0; slotIdx < SLOT_TIMES.size(); slotIdx++) {
                        if (createdCount >= MAX_NEW_SHOWS_PER_RUN) {
                            return createdCount;
                        }
                        Movie movie = activeMovies.get((int) ((screen.getId() + dayOffset + slotIdx) % activeMovies.size()));
                        Long formatId = movieFormatRepository.findByIdMovieId(movie.getId()).stream()
                                .map(mf -> mf.getId().getFormatId())
                                .filter(screenFormatIds::contains)
                                .findFirst()
                                .orElse(null);
                        Long languageId = movieLanguageRepository.findByIdMovieId(movie.getId()).stream()
                                .map(ml -> ml.getId().getLanguageId())
                                .findFirst()
                                .orElse(null);
                        if (formatId == null || languageId == null) {
                            continue;
                        }

                        ZonedDateTime startZoned = ZonedDateTime.of(targetDate, SLOT_TIMES.get(slotIdx), zone);
                        try {
                            showService.createShow(actorUserId, new CreateShowRequest(
                                    movie.getId(),
                                    screen.getId(),
                                    languageId,
                                    formatId,
                                    startZoned.toOffsetDateTime().toString(),
                                    ShowService.DEFAULT_BUFFER_MINUTES,
                                    new BigDecimal("250.00")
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
        return createdCount;
    }
}
