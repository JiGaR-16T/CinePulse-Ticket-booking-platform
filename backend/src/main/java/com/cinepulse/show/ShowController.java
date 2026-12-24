package com.cinepulse.show;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.show.ShowDtos.MovieWithShowsDto;
import com.cinepulse.show.ShowDtos.SeatLayoutDto;
import com.cinepulse.show.ShowDtos.TheatreWithShowsDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * Public showtime discovery and interactive seat layout endpoints.
 * Seat layout supports optional JWT Bearer authentication to compute {@code HELD_BY_ME}.
 */
@RestController
@RequestMapping("/api/v1/shows")
@Profile("!foundation-smoke")
public class ShowController {

    private final ShowService showService;
    @Autowired(required = false)
    private ShowAutoScheduler showAutoScheduler;

    public ShowController(ShowService showService) {
        this.showService = showService;
    }

    @GetMapping("/movie/{movieId}/grouped")
    public ResponseEntity<List<TheatreWithShowsDto>> getMovieShowsGrouped(
            @PathVariable("movieId") long movieId,
            @RequestParam(name = "cityId") long cityId,
            @RequestParam(name = "date") String date,
            @RequestParam(name = "formatId", required = false) Long formatId,
            @RequestParam(name = "languageId", required = false) Long languageId,
            @RequestParam(name = "minPrice", required = false) BigDecimal minPrice,
            @RequestParam(name = "maxPrice", required = false) BigDecimal maxPrice,
            @RequestParam(name = "cancellableOnly", required = false) Boolean cancellableOnly
    ) {
        if (showAutoScheduler != null) {
            showAutoScheduler.ensureShowsForMovieInCityOnDate(movieId, cityId, date);
        }
        return ResponseEntity.ok(showService.getMovieShowsGrouped(
                movieId, cityId, date, formatId, languageId, minPrice, maxPrice, cancellableOnly
        ));
    }

    @GetMapping("/theater/{theaterId}/grouped")
    public ResponseEntity<List<MovieWithShowsDto>> getTheaterShowsGrouped(
            @PathVariable("theaterId") long theaterId,
            @RequestParam(name = "date") String date
    ) {
        return ResponseEntity.ok(showService.getTheaterShowsGrouped(theaterId, date));
    }

    @GetMapping("/{showId}/seat-layout")
    public ResponseEntity<SeatLayoutDto> getSeatLayout(
            @PathVariable("showId") long showId,
            @AuthenticationPrincipal AuthenticatedUser caller
    ) {
        Long callerUserId = caller != null ? caller.uid() : null;
        return ResponseEntity.ok(showService.getSeatLayout(showId, callerUserId));
    }
}
