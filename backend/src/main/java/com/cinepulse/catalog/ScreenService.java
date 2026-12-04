package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.AdminScreenDto;
import com.cinepulse.catalog.CatalogDtos.FormatDto;
import com.cinepulse.catalog.CatalogDtos.ScreenRequest;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Profile("!foundation-smoke")
public class ScreenService {

    private final EntityManager entityManager;
    private final ScreenRepository screenRepository;
    private final TheaterRepository theaterRepository;
    private final FormatRepository formatRepository;
    private final ScreenFormatRepository screenFormatRepository;
    private final CatalogCacheService cacheService;
    private final AuditService auditService;

    public ScreenService(
            EntityManager entityManager,
            ScreenRepository screenRepository,
            TheaterRepository theaterRepository,
            FormatRepository formatRepository,
            ScreenFormatRepository screenFormatRepository,
            CatalogCacheService cacheService,
            AuditService auditService
    ) {
        this.entityManager = entityManager;
        this.screenRepository = screenRepository;
        this.theaterRepository = theaterRepository;
        this.formatRepository = formatRepository;
        this.screenFormatRepository = screenFormatRepository;
        this.cacheService = cacheService;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminScreenDto> listAdminScreens(Long theaterId, int page, int size) {
        CatalogValidation.validatePagination(page, size);
        Sort sort = Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));
        Page<Screen> result = screenRepository.searchAdmin(theaterId, PageRequest.of(page, size, sort));
        List<Screen> screens = result.getContent();
        if (screens.isEmpty()) {
            return new PageResponse<>(List.of(), page, size, result.getTotalElements(), result.getTotalPages(), result.isLast());
        }
        List<Long> screenIds = screens.stream().map(Screen::getId).toList();
        Map<Long, List<FormatDto>> formatsMap = loadFormatsByScreenIds(screenIds);
        List<AdminScreenDto> content = screens.stream()
                .map(s -> toDto(s, formatsMap.getOrDefault(s.getId(), List.of())))
                .toList();
        return new PageResponse<>(content, page, size, result.getTotalElements(), result.getTotalPages(), result.isLast());
    }

    @Transactional(readOnly = true)
    public AdminScreenDto getAdminScreen(long id) {
        Screen screen = requireScreen(id);
        screen.getTheater().getName();
        List<FormatDto> formats = loadFormatsByScreenIds(List.of(id)).getOrDefault(id, List.of());
        return toDto(screen, formats);
    }

    @Transactional
    public AdminScreenDto createScreen(long actorId, ScreenRequest req) {
        Theater theater = theaterRepository.findById(req.theaterId())
                .orElseThrow(() -> new BadRequestException("UNKNOWN_THEATER", "Theater does not exist: " + req.theaterId()));
        if (screenRepository.existsByTheaterIdAndNameIgnoreCase(theater.getId(), req.name())) {
            throw new ConflictException("DUPLICATE_SCREEN", "Screen name already exists in this theater");
        }
        List<Format> formats = validateFormats(req.formatIds());

        Screen saved = screenRepository.saveAndFlush(new Screen(theater, req.name(), 0, req.soundType()));
        if (!formats.isEmpty()) {
            screenFormatRepository.saveAll(formats.stream().map(f -> new ScreenFormat(saved, f)).toList());
            entityManager.flush();
        }
        auditService.record(
                actorId,
                "ADMIN_SCREEN_CREATE",
                "screens",
                saved.getId(),
                Map.of("theaterId", theater.getId(), "name", saved.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(saved, formats.stream().map(MetadataService::toDto).toList());
    }

    @Transactional
    public AdminScreenDto updateScreen(long actorId, long id, ScreenRequest req) {
        Screen screen = requireScreen(id);
        Theater theater = theaterRepository.findById(req.theaterId())
                .orElseThrow(() -> new BadRequestException("UNKNOWN_THEATER", "Theater does not exist: " + req.theaterId()));
        if (screenRepository.existsByTheaterIdAndNameIgnoreCaseAndIdNot(theater.getId(), req.name(), id)) {
            throw new ConflictException("DUPLICATE_SCREEN", "Screen name already exists in this theater");
        }
        List<Format> targetFormats = validateFormats(req.formatIds());
        Set<Long> targetIds = targetFormats.stream().map(Format::getId).collect(Collectors.toCollection(LinkedHashSet::new));

        List<ScreenFormat> existingLinks = screenFormatRepository.findWithFormatByScreenIds(List.of(id));
        Set<Long> existingIds = existingLinks.stream()
                .map(sf -> sf.getId().getFormatId())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<Long> removedIds = existingIds.stream()
                .filter(fid -> !targetIds.contains(fid))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Long> addedIds = targetIds.stream()
                .filter(fid -> !existingIds.contains(fid))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (!removedIds.isEmpty()) {
            Number referencingShows = (Number) entityManager.createNativeQuery("""
                    SELECT COUNT(*)
                    FROM public.shows sh
                    WHERE sh.screen_id = :screenId AND sh.format_id IN (:removedFormatIds)
                    """)
                    .setParameter("screenId", id)
                    .setParameter("removedFormatIds", removedIds)
                    .getSingleResult();
            if (referencingShows.longValue() > 0) {
                throw new ConflictException(
                        "SCREEN_FORMAT_IN_USE",
                        "Cannot remove format used by an existing show on this screen"
                );
            }
            screenFormatRepository.deleteByScreenIdAndFormatIdIn(id, removedIds);
            entityManager.flush();
        }

        if (!addedIds.isEmpty()) {
            Map<Long, Format> formatMap = targetFormats.stream()
                    .collect(Collectors.toMap(Format::getId, f -> f));
            List<ScreenFormat> toAdd = addedIds.stream()
                    .map(fid -> new ScreenFormat(screen, formatMap.get(fid)))
                    .toList();
            screenFormatRepository.saveAll(toAdd);
        }

        screen.update(theater, req.name(), req.soundType());
        entityManager.flush();

        auditService.record(
                actorId,
                "ADMIN_SCREEN_UPDATE",
                "screens",
                screen.getId(),
                Map.of("theaterId", theater.getId(), "name", screen.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return getAdminScreen(id);
    }

    @Transactional
    public void deleteScreen(long actorId, long id) {
        Screen screen = requireScreen(id);
        screenRepository.delete(screen);
        screenRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_SCREEN_DELETE",
                "screens",
                id,
                Map.of("name", screen.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
    }

    private List<Format> validateFormats(List<Long> rawIds) {
        Set<Long> distinctIds = new LinkedHashSet<>(rawIds);
        if (distinctIds.isEmpty()) {
            return List.of();
        }
        List<Format> formats = formatRepository.findByIdIn(distinctIds);
        Set<Long> foundIds = formats.stream().map(Format::getId).collect(Collectors.toSet());
        List<Long> missing = distinctIds.stream().filter(fid -> !foundIds.contains(fid)).toList();
        if (!missing.isEmpty()) {
            throw new BadRequestException("INVALID_LOOKUP_IDS", "Unknown formatIds=" + missing);
        }
        return formats;
    }

    private Map<Long, List<FormatDto>> loadFormatsByScreenIds(List<Long> screenIds) {
        Map<Long, List<FormatDto>> map = new LinkedHashMap<>();
        for (ScreenFormat sf : screenFormatRepository.findWithFormatByScreenIds(screenIds)) {
            map.computeIfAbsent(sf.getId().getScreenId(), k -> new ArrayList<>())
                    .add(MetadataService.toDto(sf.getFormat()));
        }
        return map;
    }

    private Screen requireScreen(long id) {
        return screenRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("SCREEN_NOT_FOUND", "Screen not found"));
    }

    private static AdminScreenDto toDto(Screen screen, List<FormatDto> formats) {
        Theater t = screen.getTheater();
        return new AdminScreenDto(
                screen.getId(),
                t.getId(),
                t.getName(),
                screen.getName(),
                screen.getTotalSeats(),
                screen.getSoundType(),
                formats
        );
    }
}
