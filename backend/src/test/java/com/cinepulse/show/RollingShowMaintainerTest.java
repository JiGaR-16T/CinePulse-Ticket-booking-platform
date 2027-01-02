package com.cinepulse.show;

import com.cinepulse.catalog.CatalogCacheService;
import com.cinepulse.show.RollingShowMaintainer.MaintainResult;
import com.cinepulse.show.ShowDtos.CreateShowRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RollingShowMaintainerTest {

    private static final Instant NOW = Instant.parse("2027-01-02T14:40:00Z"); // 20:10 IST
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void doesNothingWhenDisabled() {
        ShowService showService = mock(ShowService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CatalogCacheService cache = mock(CatalogCacheService.class);

        RollingShowMaintainer maintainer = new RollingShowMaintainer(
                showService, jdbc, cache, FIXED_CLOCK, false, 4, "Mumbai", 2, new BigDecimal("200.00")
        );

        MaintainResult result = maintainer.maintainOnce();
        assertEquals(0, result.prunedShows());
        assertEquals(0, result.createdShows());
        verify(jdbc, never()).update(anyString(), any(Timestamp.class));
        verify(showService, never()).createShow(any(), any());
    }

    @Test
    void prunesOnlyUnbookedPastShowsAndSchedulesRollingWindowWithFixedBasePrice() {
        ShowService showService = mock(ShowService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CatalogCacheService cache = mock(CatalogCacheService.class);

        when(jdbc.update(contains("NOT EXISTS (SELECT 1 FROM bookings"), any(Timestamp.class)))
                .thenReturn(12);

        when(jdbc.query(contains("FROM cities c"), any(RowMapper.class)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getLong("id")).thenReturn(1L);
                    when(rs.getString("name")).thenReturn("Mumbai");
                    when(rs.getString("timezone")).thenReturn("Asia/Kolkata");
                    return List.of(mapper.mapRow(rs, 0));
                });

        when(jdbc.query(contains("FROM movies"), any(RowMapper.class), any(java.sql.Date.class)))
                .thenAnswer(inv -> {
                    RowMapper<?> mapper = inv.getArgument(1);
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getLong("id")).thenReturn(30L);
                    when(rs.getInt("duration_minutes")).thenReturn(130);
                    when(rs.getDate("release_date")).thenReturn(java.sql.Date.valueOf("2026-12-01"));
                    return List.of(mapper.mapRow(rs, 0));
                });

        when(jdbc.queryForList(contains("FROM screens sc"), eq(Long.class), eq(1L)))
                .thenReturn(List.of(101L));
        when(jdbc.queryForList(contains("FROM screen_formats"), eq(Long.class), eq(101L)))
                .thenReturn(List.of(1L));
        when(jdbc.queryForList(contains("FROM movie_languages"), eq(Long.class), eq(30L)))
                .thenReturn(List.of(2L));
        when(jdbc.queryForList(contains("FROM movie_formats"), eq(Long.class), eq(30L)))
                .thenReturn(List.of(1L));

        // 0 existing scheduled shows for each day
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Integer.class), anyLong(), anyLong(), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(0);
        // screen is free
        when(jdbc.queryForObject(contains("cleaning_end_at"), eq(Integer.class), anyLong(), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(0);

        RollingShowMaintainer maintainer = new RollingShowMaintainer(
                showService, jdbc, cache, FIXED_CLOCK, true, 2, "Mumbai", 2, new BigDecimal("200.00")
        );

        MaintainResult result = maintainer.maintainOnce();
        // Today (20:10 IST) has only 1 remaining slot (22:30+offset); tomorrow has 2 slots => 3 created
        assertEquals(12, result.prunedShows());
        assertEquals(3, result.createdShows());

        ArgumentCaptor<CreateShowRequest> captor = ArgumentCaptor.forClass(CreateShowRequest.class);
        verify(showService, times(3)).createShow(isNull(), captor.capture());
        for (CreateShowRequest req : captor.getAllValues()) {
            assertEquals(0, new BigDecimal("200.00").compareTo(req.basePrice()));
            assertEquals(30L, req.movieId());
            assertEquals(101L, req.screenId());
            assertEquals(1L, req.formatId());
            assertEquals(2L, req.languageId());
        }
        verify(cache, times(1)).evictCatalogCachesAfterCommit();
    }
}
