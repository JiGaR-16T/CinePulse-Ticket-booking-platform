package com.cinepulse.show;

import com.cinepulse.catalog.Movie;
import com.cinepulse.catalog.MovieFormat;
import com.cinepulse.catalog.MovieFormatId;
import com.cinepulse.catalog.MovieFormatRepository;
import com.cinepulse.catalog.MovieLanguage;
import com.cinepulse.catalog.MovieLanguageId;
import com.cinepulse.catalog.MovieLanguageRepository;
import com.cinepulse.catalog.MovieRepository;
import com.cinepulse.catalog.Screen;
import com.cinepulse.catalog.ScreenFormat;
import com.cinepulse.catalog.ScreenFormatId;
import com.cinepulse.catalog.ScreenFormatRepository;
import com.cinepulse.catalog.ScreenRepository;
import com.cinepulse.catalog.Theater;
import com.cinepulse.catalog.TheaterRepository;
import com.cinepulse.common.ConflictException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShowAutoSchedulerTest {

    @Test
    void schedulesNext7DaysIdempotentlyAndHandlesOverlapConflicts() {
        ShowService showService = mock(ShowService.class);
        TheaterRepository theaterRepo = mock(TheaterRepository.class);
        ScreenRepository screenRepo = mock(ScreenRepository.class);
        MovieRepository movieRepo = mock(MovieRepository.class);
        MovieLanguageRepository movieLangRepo = mock(MovieLanguageRepository.class);
        MovieFormatRepository movieFmtRepo = mock(MovieFormatRepository.class);
        ScreenFormatRepository screenFmtRepo = mock(ScreenFormatRepository.class);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-08T00:00:00Z"), ZoneOffset.UTC);

        Movie movie = mock(Movie.class);
        when(movie.isActive()).thenReturn(true);
        when(movie.getId()).thenReturn(10L);

        Theater theater = mock(Theater.class);
        when(theater.isActive()).thenReturn(true);
        when(theater.getId()).thenReturn(20L);
        when(theater.getTimezone()).thenReturn("Asia/Kolkata");

        Screen screen = mock(Screen.class);
        when(screen.getId()).thenReturn(30L);

        ScreenFormat sf = mock(ScreenFormat.class);
        when(sf.getId()).thenReturn(new ScreenFormatId(30L, 1L));
        MovieFormat mf = mock(MovieFormat.class);
        when(mf.getId()).thenReturn(new MovieFormatId(10L, 1L));
        MovieLanguage ml = mock(MovieLanguage.class);
        when(ml.getId()).thenReturn(new MovieLanguageId(10L, 2L));

        when(movieRepo.findAll()).thenReturn(List.of(movie));
        when(theaterRepo.findAll()).thenReturn(List.of(theater));
        when(screenRepo.findByTheaterIdOrderByIdAsc(20L)).thenReturn(List.of(screen));
        when(screenFmtRepo.findByIdScreenId(30L)).thenReturn(List.of(sf));
        when(movieFmtRepo.findByIdMovieId(10L)).thenReturn(List.of(mf));
        when(movieLangRepo.findByIdMovieId(10L)).thenReturn(List.of(ml));

        // First call succeeds 81 times across 15 days (5 weekday slots + 6 Fri-Sun slots)
        ShowAutoScheduler scheduler = new ShowAutoScheduler(
                showService, theaterRepo, screenRepo, movieRepo, movieLangRepo, movieFmtRepo, screenFmtRepo, fixedClock, true
        );
        int created = scheduler.autoScheduleNext7Days(1L);
        assertThat(created).isEqualTo(81);
        verify(showService, times(81)).createShow(eq(1L), any());

        // Second run hits ConflictException -> 0 created, no exception thrown
        Mockito.reset(showService);
        when(showService.createShow(anyLong(), any())).thenThrow(new ConflictException("SHOW_OVERLAP", "Overlaps"));
        int createdSecond = scheduler.autoScheduleNext7Days(1L);
        assertThat(createdSecond).isZero();
    }
}
