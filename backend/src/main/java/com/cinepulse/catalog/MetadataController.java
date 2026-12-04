package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.FormatDto;
import com.cinepulse.catalog.CatalogDtos.GenreDto;
import com.cinepulse.catalog.CatalogDtos.LanguageDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Profile("!foundation-smoke")
public class MetadataController {

    private final MetadataService metadataService;

    public MetadataController(MetadataService metadataService) {
        this.metadataService = metadataService;
    }

    @GetMapping("/genres")
    public ResponseEntity<List<GenreDto>> listGenres() {
        return ResponseEntity.ok(metadataService.listGenres());
    }

    @GetMapping("/languages")
    public ResponseEntity<List<LanguageDto>> listLanguages() {
        return ResponseEntity.ok(metadataService.listLanguages());
    }

    @GetMapping("/formats")
    public ResponseEntity<List<FormatDto>> listFormats() {
        return ResponseEntity.ok(metadataService.listFormats());
    }
}
