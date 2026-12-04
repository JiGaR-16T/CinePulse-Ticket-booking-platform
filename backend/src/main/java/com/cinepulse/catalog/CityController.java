package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.CityDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/cities")
@Profile("!foundation-smoke")
public class CityController {

    private final CityService cityService;

    public CityController(CityService cityService) {
        this.cityService = cityService;
    }

    @GetMapping
    public ResponseEntity<List<CityDto>> listCities(
            @RequestParam(name = "search", required = false) String search
    ) {
        return ResponseEntity.ok(cityService.listPublicCities(search));
    }
}
