package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.CityDto;
import com.cinepulse.catalog.CatalogDtos.CityRequest;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.PageResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

@Service
@Profile("!foundation-smoke")
public class CityService {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.asc("name"),
            Sort.Order.asc("state"),
            Sort.Order.asc("id")
    );

    private final CityRepository cityRepository;
    private final CatalogCacheService cacheService;
    private final AuditService auditService;

    public CityService(CityRepository cityRepository, CatalogCacheService cacheService, AuditService auditService) {
        this.cityRepository = cityRepository;
        this.cacheService = cacheService;
        this.auditService = auditService;
    }

    public List<CityDto> listPublicCities(String search) {
        if (!StringUtils.hasText(search)) {
            return cacheService.getOrLoadCities(() ->
                    cityRepository.findAllByOrderByNameAscStateAscIdAsc().stream()
                            .map(CityService::toDto)
                            .toList()
            );
        }
        String pattern = CatalogValidation.toLowerLikePattern(search);
        return cityRepository.search(pattern, PageRequest.of(0, 200, DEFAULT_SORT))
                .getContent()
                .stream()
                .map(CityService::toDto)
                .toList();
    }

    public PageResponse<CityDto> listAdminCities(String search, int page, int size) {
        CatalogValidation.validatePagination(page, size);
        String pattern = CatalogValidation.toLowerLikePattern(search);
        Page<City> result = cityRepository.search(pattern, PageRequest.of(page, size, DEFAULT_SORT));
        List<CityDto> content = result.getContent().stream().map(CityService::toDto).toList();
        return new PageResponse<>(content, page, size, result.getTotalElements(), result.getTotalPages(), result.isLast());
    }

    public CityDto getAdminCity(long id) {
        return toDto(requireCity(id));
    }

    @Transactional
    public CityDto createCity(long actorId, CityRequest req) {
        if (cityRepository.existsByNameIgnoreCaseAndStateIgnoreCase(req.name(), req.state())) {
            throw new ConflictException("DUPLICATE_CITY", "City already exists in this state");
        }
        City saved = cityRepository.saveAndFlush(new City(req.name(), req.state(), Boolean.TRUE.equals(req.isPopular())));
        auditService.record(
                actorId,
                "ADMIN_CITY_CREATE",
                "cities",
                saved.getId(),
                Map.of("name", saved.getName(), "state", saved.getState(), "isPopular", saved.isPopular())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(saved);
    }

    @Transactional
    public CityDto updateCity(long actorId, long id, CityRequest req) {
        City city = requireCity(id);
        if (cityRepository.existsByNameIgnoreCaseAndStateIgnoreCaseAndIdNot(req.name(), req.state(), id)) {
            throw new ConflictException("DUPLICATE_CITY", "City already exists in this state");
        }
        city.update(req.name(), req.state(), Boolean.TRUE.equals(req.isPopular()));
        cityRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_CITY_UPDATE",
                "cities",
                city.getId(),
                Map.of("name", city.getName(), "state", city.getState(), "isPopular", city.isPopular())
        );
        cacheService.evictCatalogCachesAfterCommit();
        return toDto(city);
    }

    @Transactional
    public void deleteCity(long actorId, long id) {
        City city = requireCity(id);
        cityRepository.delete(city);
        cityRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_CITY_DELETE",
                "cities",
                id,
                Map.of("name", city.getName(), "state", city.getState())
        );
        cacheService.evictCatalogCachesAfterCommit();
    }

    private City requireCity(long id) {
        return cityRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("CITY_NOT_FOUND", "City not found"));
    }

    static CityDto toDto(City city) {
        return new CityDto(city.getId(), city.getName(), city.getState(), city.isPopular());
    }
}
