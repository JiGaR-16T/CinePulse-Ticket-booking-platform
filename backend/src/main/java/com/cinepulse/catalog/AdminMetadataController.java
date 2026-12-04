package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.FormatDto;
import com.cinepulse.catalog.CatalogDtos.FormatRequest;
import com.cinepulse.catalog.CatalogDtos.GenreDto;
import com.cinepulse.catalog.CatalogDtos.GenreRequest;
import com.cinepulse.catalog.CatalogDtos.LanguageDto;
import com.cinepulse.catalog.CatalogDtos.LanguageRequest;
import com.cinepulse.common.AuthenticatedUser;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminMetadataController {

    private final MetadataService metadataService;

    public AdminMetadataController(MetadataService metadataService) {
        this.metadataService = metadataService;
    }

    @GetMapping("/genres")
    public ResponseEntity<List<GenreDto>> listGenres() {
        return ResponseEntity.ok(metadataService.listGenres());
    }

    @GetMapping("/genres/{id}")
    public ResponseEntity<GenreDto> getGenre(@PathVariable("id") long id) {
        return ResponseEntity.ok(metadataService.getGenre(id));
    }

    @PostMapping("/genres")
    public ResponseEntity<GenreDto> createGenre(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody GenreRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(metadataService.createGenre(actor.uid(), request));
    }

    @PutMapping("/genres/{id}")
    public ResponseEntity<GenreDto> updateGenre(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody GenreRequest request
    ) {
        return ResponseEntity.ok(metadataService.updateGenre(actor.uid(), id, request));
    }

    @DeleteMapping("/genres/{id}")
    public ResponseEntity<Void> deleteGenre(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        metadataService.deleteGenre(actor.uid(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/languages")
    public ResponseEntity<List<LanguageDto>> listLanguages() {
        return ResponseEntity.ok(metadataService.listLanguages());
    }

    @GetMapping("/languages/{id}")
    public ResponseEntity<LanguageDto> getLanguage(@PathVariable("id") long id) {
        return ResponseEntity.ok(metadataService.getLanguage(id));
    }

    @PostMapping("/languages")
    public ResponseEntity<LanguageDto> createLanguage(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody LanguageRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(metadataService.createLanguage(actor.uid(), request));
    }

    @PutMapping("/languages/{id}")
    public ResponseEntity<LanguageDto> updateLanguage(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody LanguageRequest request
    ) {
        return ResponseEntity.ok(metadataService.updateLanguage(actor.uid(), id, request));
    }

    @DeleteMapping("/languages/{id}")
    public ResponseEntity<Void> deleteLanguage(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        metadataService.deleteLanguage(actor.uid(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/formats")
    public ResponseEntity<List<FormatDto>> listFormats() {
        return ResponseEntity.ok(metadataService.listFormats());
    }

    @GetMapping("/formats/{id}")
    public ResponseEntity<FormatDto> getFormat(@PathVariable("id") long id) {
        return ResponseEntity.ok(metadataService.getFormat(id));
    }

    @PostMapping("/formats")
    public ResponseEntity<FormatDto> createFormat(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody FormatRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(metadataService.createFormat(actor.uid(), request));
    }

    @PutMapping("/formats/{id}")
    public ResponseEntity<FormatDto> updateFormat(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody FormatRequest request
    ) {
        return ResponseEntity.ok(metadataService.updateFormat(actor.uid(), id, request));
    }

    @DeleteMapping("/formats/{id}")
    public ResponseEntity<Void> deleteFormat(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id
    ) {
        metadataService.deleteFormat(actor.uid(), id);
        return ResponseEntity.noContent().build();
    }
}
