package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.AdminMovieDto;
import com.cinepulse.catalog.CatalogDtos.AdminMovieRequest;
import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/movies")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminMovieController {

    private final MovieService movieService;

    public AdminMovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminMovieDto>> listMovies(
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(movieService.listAdminMovies(search, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminMovieDto> getMovie(@PathVariable("id") long id) {
        return ResponseEntity.ok(movieService.getAdminMovie(id));
    }

    @PostMapping
    public ResponseEntity<AdminMovieDto> createMovie(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody AdminMovieRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(movieService.createMovie(actor.uid(), request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<AdminMovieDto> updateMovie(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody AdminMovieRequest request
    ) {
        return ResponseEntity.ok(movieService.updateMovie(actor.uid(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMovie(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        movieService.deleteMovie(actor.uid(), id);
        return ResponseEntity.noContent().build();
    }
}
