package com.cinepulse.tmdb;

import com.cinepulse.common.NotFoundException;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieDetailDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieSummaryDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbStatusDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tmdb")
@Profile("!foundation-smoke")
public class TmdbProxyController {

    private final TmdbClient tmdbClient;

    public TmdbProxyController(TmdbClient tmdbClient) {
        this.tmdbClient = tmdbClient;
    }

    @GetMapping("/status")
    public ResponseEntity<TmdbStatusDto> getStatus() {
        return ResponseEntity.ok(tmdbClient.getStatus());
    }

    @GetMapping("/movies/{category}")
    public ResponseEntity<List<TmdbMovieSummaryDto>> getMoviesByCategory(
            @PathVariable("category") String category,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "region", defaultValue = "IN") String region
    ) {
        return ResponseEntity.ok(tmdbClient.getMoviesByCategory(category, page, region));
    }

    @GetMapping("/search")
    public ResponseEntity<List<TmdbMovieSummaryDto>> searchMovies(
            @RequestParam(name = "query", required = false, defaultValue = "") String query,
            @RequestParam(name = "page", defaultValue = "1") int page
    ) {
        return ResponseEntity.ok(tmdbClient.searchMovies(query, page));
    }

    @GetMapping("/movie/{tmdbId}")
    public ResponseEntity<TmdbMovieDetailDto> getMovieDetail(@PathVariable("tmdbId") long tmdbId) {
        return ResponseEntity.ok(tmdbClient.getMovieDetail(tmdbId)
                .orElseThrow(() -> new NotFoundException("TMDB_MOVIE_NOT_FOUND", "TMDB movie not found or proxy unconfigured")));
    }
}
