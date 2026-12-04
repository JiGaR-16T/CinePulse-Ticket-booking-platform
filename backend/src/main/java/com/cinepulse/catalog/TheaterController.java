package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.TheaterSummaryDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/theaters")
@Profile("!foundation-smoke")
public class TheaterController {

    private final TheaterService theaterService;

    public TheaterController(TheaterService theaterService) {
        this.theaterService = theaterService;
    }

    @GetMapping("/city/{cityId}")
    public ResponseEntity<List<TheaterSummaryDto>> listTheatersByCity(
            @PathVariable("cityId") long cityId,
            @RequestParam(name = "search", required = false) String search
    ) {
        return ResponseEntity.ok(theaterService.listTheatersByCity(cityId, search));
    }
}
