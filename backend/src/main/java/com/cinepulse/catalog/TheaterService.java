package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.AdminTheaterDto;
import com.cinepulse.catalog.CatalogDtos.TheaterRequest;
import com.cinepulse.catalog.CatalogDtos.TheaterSummaryDto;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Service
@Profile("!foundation-smoke")
public class TheaterService {

    private static final String DELIM = "\u001F";

    private final EntityManager entityManager;
    private final TheaterRepository theaterRepository;
    private final CityRepository cityRepository;
    private final CatalogCacheService cacheService;
    private final AuditService auditService;

    public TheaterService(
            EntityManager entityManager,
            TheaterRepository theaterRepository,
            CityRepository cityRepository,
            CatalogCacheService cacheService,
            AuditService auditService
    ) {
        this.entityManager = entityManager;
        this.theaterRepository = theaterRepository;
        this.cityRepository = cityRepository;
        this.cacheService = cacheService;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<TheaterSummaryDto> listTheatersByCity(long cityId, String search) {
        if (cityId <= 0) {
            throw new BadRequestException("INVALID_PARAMETER", "cityId must be positive");
        }
        if (!cityRepository.existsById(cityId)) {
            throw new NotFoundException("CITY_NOT_FOUND", "City not found");
        }

        String searchPattern = CatalogValidation.toIlikePattern(search);
        String searchClause = searchPattern != null
                ? "AND (t.name ILIKE :searchPattern ESCAPE '\\' OR COALESCE(t.area, '') ILIKE :searchPattern ESCAPE '\\')"
                : "";

        String sql = """
                SELECT
                  t.id,
                  t.name,
                  t.area,
                  t.address,
                  t.timezone,
                  t.allows_cancellation,
                  COUNT(DISTINCT sc.id) AS screen_count,
                  COALESCE(STRING_AGG(DISTINCT sc.sound_type, chr(31)) FILTER (WHERE sc.sound_type IS NOT NULL AND BTRIM(sc.sound_type) <> ''), '') AS sound_types,
                  COALESCE(STRING_AGG(DISTINCT f.code, chr(31)) FILTER (WHERE f.code IS NOT NULL), '') AS supported_formats,
                  COALESCE(array_to_string(t.facilities, chr(31)), '') AS facilities_str,
                  COALESCE((
                    SELECT COUNT(*)
                    FROM public.shows sh
                    INNER JOIN public.screens sc2 ON sc2.id = sh.screen_id
                    WHERE sc2.theater_id = t.id
                      AND sh.status = 'SCHEDULED'
                      AND sh.start_at > NOW()
                      AND (sh.start_at AT TIME ZONE t.timezone)::date = (NOW() AT TIME ZONE t.timezone)::date
                  ), 0) AS shows_today_count
                FROM public.theaters t
                LEFT JOIN public.screens sc ON sc.theater_id = t.id
                LEFT JOIN public.screen_formats sf ON sf.screen_id = sc.id
                LEFT JOIN public.formats f ON f.id = sf.format_id
                WHERE t.city_id = :cityId
                  AND t.is_active = TRUE
                  %s
                GROUP BY t.id, t.name, t.area, t.address, t.timezone, t.allows_cancellation, t.facilities
                ORDER BY t.name ASC, t.id ASC
                LIMIT 50
                """.formatted(searchClause);

        Query query = entityManager.createNativeQuery(sql);
        query.setParameter("cityId", cityId);
        if (searchPattern != null) {
            query.setParameter("searchPattern", searchPattern);
        }

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        List<TheaterSummaryDto> result = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            result.add(new TheaterSummaryDto(
                    ((Number) row[0]).longValue(),
                    (String) row[1],
                    (String) row[2],
                    (String) row[3],
                    (String) row[4],
                    Boolean.TRUE.equals(row[5]),
                    ((Number) row[6]).longValue(),
                    splitSorted((String) row[7]),
                    splitSorted((String) row[8]),
                    splitSorted((String) row[9]),
                    ((Number) row[10]).longValue()
            ));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminTheaterDto> listAdminTheaters(Long cityId, String search, int page, int size) {
        CatalogValidation.validatePagination(page, size);
        String pattern = CatalogValidation.toLowerLikePattern(search);
        Sort sort = Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));
        Page<Theater> result = theaterRepository.searchAdmin(cityId, pattern, PageRequest.of(page, size, sort));
        List<AdminTheaterDto> content = result.getContent().stream().map(TheaterService::toAdminDto).toList();
        return new PageResponse<>(content, page, size, result.getTotalElements(), result.getTotalPages(), result.isLast());
    }

    @Transactional(readOnly = true)
    public AdminTheaterDto getAdminTheater(long id) {
        Theater t = requireTheater(id);
        t.getCity().getName();
        return toAdminDto(t);
    }

    @Transactional
    public AdminTheaterDto createTheater(long actorId, TheaterRequest req) {
        City city = cityRepository.findById(req.cityId())
                .orElseThrow(() -> new BadRequestException("UNKNOWN_CITY", "City does not exist: " + req.cityId()));
        String zone = CatalogValidation.validateIanaRegionZone(req.timezone());
        String logoUrl = CatalogValidation.validateOptionalHttpUrl(req.logoUrl(), "logoUrl");

        Theater saved = theaterRepository.saveAndFlush(new Theater(
                city,
                req.name(),
                req.area(),
                req.address(),
                zone,
                logoUrl,
                req.allowsCancellation() == null || req.allowsCancellation(),
                req.isActive() == null || req.isActive()
        ));
        auditService.record(
                actorId,
                "ADMIN_THEATER_CREATE",
                "theaters",
                saved.getId(),
                Map.of("cityId", city.getId(), "name", saved.getName(), "isActive", saved.isActive())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toAdminDto(saved);
    }

    @Transactional
    public AdminTheaterDto updateTheater(long actorId, long id, TheaterRequest req) {
        Theater theater = requireTheater(id);
        City city = cityRepository.findById(req.cityId())
                .orElseThrow(() -> new BadRequestException("UNKNOWN_CITY", "City does not exist: " + req.cityId()));
        String zone = CatalogValidation.validateIanaRegionZone(req.timezone());
        String logoUrl = CatalogValidation.validateOptionalHttpUrl(req.logoUrl(), "logoUrl");

        theater.update(
                city,
                req.name(),
                req.area(),
                req.address(),
                zone,
                logoUrl,
                req.allowsCancellation() == null || req.allowsCancellation(),
                req.isActive() == null || req.isActive()
        );
        theaterRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_THEATER_UPDATE",
                "theaters",
                theater.getId(),
                Map.of("cityId", city.getId(), "name", theater.getName(), "isActive", theater.isActive())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toAdminDto(theater);
    }

    @Transactional
    public void deleteTheater(long actorId, long id) {
        Theater theater = requireTheater(id);
        theaterRepository.delete(theater);
        theaterRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_THEATER_DELETE",
                "theaters",
                id,
                Map.of("name", theater.getName())
        );
        cacheService.evictCatalogCachesAfterCommit();
    }

    private Theater requireTheater(long id) {
        return theaterRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("THEATER_NOT_FOUND", "Theater not found"));
    }

    private static List<String> splitSorted(String raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(raw.split(DELIM))
                .filter(s -> !s.isBlank())
                .sorted()
                .toList();
    }

    private static AdminTheaterDto toAdminDto(Theater t) {
        City c = t.getCity();
        return new AdminTheaterDto(
                t.getId(),
                c.getId(),
                c.getName(),
                c.getState(),
                t.getName(),
                t.getArea(),
                t.getAddress(),
                t.getTimezone(),
                t.getLogoUrl(),
                t.isAllowsCancellation(),
                t.isActive(),
                t.getFacilities()
        );
    }
}
