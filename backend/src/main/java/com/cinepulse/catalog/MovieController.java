package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.MovieCardDto;
import com.cinepulse.catalog.CatalogDtos.MovieDetailDto;
import com.cinepulse.common.PageResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/movies")
@Profile("!foundation-smoke")
public class MovieController {

    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @GetMapping("/filter")
    public ResponseEntity<PageResponse<MovieCardDto>> filterMovies(
            @RequestParam(name = "cityId", required = false) Long cityId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "genreId", required = false) Long genreId,
            @RequestParam(name = "languageId", required = false) Long languageId,
            @RequestParam(name = "formatId", required = false) Long formatId,
            @RequestParam(name = "title", required = false) String title,
            @RequestParam(name = "minRating", required = false) BigDecimal minRating,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(movieService.filterMovies(
                cityId, status, genreId, languageId, formatId, title, minRating, sort, page, size
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<MovieDetailDto> getMovieDetail(
            @PathVariable("id") long id,
            @RequestParam(name = "cityId", required = false) Long cityId
    ) {
        return ResponseEntity.ok(movieService.getMovieDetail(id, cityId));
    }
}
