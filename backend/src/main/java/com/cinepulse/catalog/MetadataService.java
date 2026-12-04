package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.FormatDto;
import com.cinepulse.catalog.CatalogDtos.FormatRequest;
import com.cinepulse.catalog.CatalogDtos.GenreDto;
import com.cinepulse.catalog.CatalogDtos.GenreRequest;
import com.cinepulse.catalog.CatalogDtos.LanguageDto;
import com.cinepulse.catalog.CatalogDtos.LanguageRequest;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@Profile("!foundation-smoke")
public class MetadataService {

    private final GenreRepository genreRepository;
    private final LanguageRepository languageRepository;
    private final FormatRepository formatRepository;
    private final AuditService auditService;
    private final CatalogCacheService cacheService;

    public MetadataService(
            GenreRepository genreRepository,
            LanguageRepository languageRepository,
            FormatRepository formatRepository,
            AuditService auditService,
            CatalogCacheService cacheService
    ) {
        this.genreRepository = genreRepository;
        this.languageRepository = languageRepository;
        this.formatRepository = formatRepository;
        this.auditService = auditService;
        this.cacheService = cacheService;
    }

    public List<GenreDto> listGenres() {
        return genreRepository.findAllByOrderByNameAscIdAsc().stream()
                .map(MetadataService::toDto)
                .toList();
    }

    public GenreDto getGenre(long id) {
        return toDto(requireGenre(id));
    }

    @Transactional
    public GenreDto createGenre(long actorId, GenreRequest req) {
        if (genreRepository.existsByNameIgnoreCase(req.name())) {
            throw new ConflictException("DUPLICATE_GENRE", "Genre name already exists");
        }
        Genre saved = genreRepository.saveAndFlush(new Genre(req.name()));
        auditService.record(actorId, "ADMIN_GENRE_CREATE", "genres", saved.getId(), Map.of("name", saved.getName()));
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(saved);
    }

    @Transactional
    public GenreDto updateGenre(long actorId, long id, GenreRequest req) {
        Genre genre = requireGenre(id);
        if (genreRepository.existsByNameIgnoreCaseAndIdNot(req.name(), id)) {
            throw new ConflictException("DUPLICATE_GENRE", "Genre name already exists");
        }
        genre.setName(req.name());
        genreRepository.flush();
        auditService.record(actorId, "ADMIN_GENRE_UPDATE", "genres", genre.getId(), Map.of("name", genre.getName()));
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(genre);
    }

    @Transactional
    public void deleteGenre(long actorId, long id) {
        Genre genre = requireGenre(id);
        genreRepository.delete(genre);
        genreRepository.flush();
        auditService.record(actorId, "ADMIN_GENRE_DELETE", "genres", id, Map.of("name", genre.getName()));
        cacheService.evictCatalogCachesAfterCommit();
    }

    public List<LanguageDto> listLanguages() {
        return languageRepository.findAllByOrderByNameAscIdAsc().stream()
                .map(MetadataService::toDto)
                .toList();
    }

    public LanguageDto getLanguage(long id) {
        return toDto(requireLanguage(id));
    }

    @Transactional
    public LanguageDto createLanguage(long actorId, LanguageRequest req) {
        if (languageRepository.existsByCodeIgnoreCase(req.code()) || languageRepository.existsByNameIgnoreCase(req.name())) {
            throw new ConflictException("DUPLICATE_LANGUAGE", "Language code or name already exists");
        }
        Language saved = languageRepository.saveAndFlush(new Language(req.code(), req.name()));
        auditService.record(
                actorId,
                "ADMIN_LANGUAGE_CREATE",
                "languages",
                saved.getId(),
                Map.of("code", saved.getCode(), "name", saved.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(saved);
    }

    @Transactional
    public LanguageDto updateLanguage(long actorId, long id, LanguageRequest req) {
        Language language = requireLanguage(id);
        if (languageRepository.existsByCodeIgnoreCaseAndIdNot(req.code(), id)
                || languageRepository.existsByNameIgnoreCaseAndIdNot(req.name(), id)) {
            throw new ConflictException("DUPLICATE_LANGUAGE", "Language code or name already exists");
        }
        language.update(req.code(), req.name());
        languageRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_LANGUAGE_UPDATE",
                "languages",
                language.getId(),
                Map.of("code", language.getCode(), "name", language.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(language);
    }

    @Transactional
    public void deleteLanguage(long actorId, long id) {
        Language language = requireLanguage(id);
        languageRepository.delete(language);
        languageRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_LANGUAGE_DELETE",
                "languages",
                id,
                Map.of("code", language.getCode(), "name", language.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
    }

    public List<FormatDto> listFormats() {
        return formatRepository.findAllByOrderByNameAscIdAsc().stream()
                .map(MetadataService::toDto)
                .toList();
    }

    public FormatDto getFormat(long id) {
        return toDto(requireFormat(id));
    }

    @Transactional
    public FormatDto createFormat(long actorId, FormatRequest req) {
        if (formatRepository.existsByCodeIgnoreCase(req.code()) || formatRepository.existsByNameIgnoreCase(req.name())) {
            throw new ConflictException("DUPLICATE_FORMAT", "Format code or name already exists");
        }
        Format saved = formatRepository.saveAndFlush(new Format(req.code(), req.name()));
        auditService.record(
                actorId,
                "ADMIN_FORMAT_CREATE",
                "formats",
                saved.getId(),
                Map.of("code", saved.getCode(), "name", saved.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(saved);
    }

    @Transactional
    public FormatDto updateFormat(long actorId, long id, FormatRequest req) {
        Format format = requireFormat(id);
        if (formatRepository.existsByCodeIgnoreCaseAndIdNot(req.code(), id)
                || formatRepository.existsByNameIgnoreCaseAndIdNot(req.name(), id)) {
            throw new ConflictException("DUPLICATE_FORMAT", "Format code or name already exists");
        }
        format.update(req.code(), req.name());
        formatRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_FORMAT_UPDATE",
                "formats",
                format.getId(),
                Map.of("code", format.getCode(), "name", format.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(format);
    }

    @Transactional
    public void deleteFormat(long actorId, long id) {
        Format format = requireFormat(id);
        formatRepository.delete(format);
        formatRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_FORMAT_DELETE",
                "formats",
                id,
                Map.of("code", format.getCode(), "name", format.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
    }

    private Genre requireGenre(long id) {
        return genreRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("GENRE_NOT_FOUND", "Genre not found"));
    }

    private Language requireLanguage(long id) {
        return languageRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("LANGUAGE_NOT_FOUND", "Language not found"));
    }

    private Format requireFormat(long id) {
        return formatRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("FORMAT_NOT_FOUND", "Format not found"));
    }

    static GenreDto toDto(Genre genre) {
        return new GenreDto(genre.getId(), genre.getName());
    }

    static LanguageDto toDto(Language language) {
        return new LanguageDto(language.getId(), language.getCode(), language.getName());
    }

    static FormatDto toDto(Format format) {
        return new FormatDto(format.getId(), format.getCode(), format.getName());
    }
}
