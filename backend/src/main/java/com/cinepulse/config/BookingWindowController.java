package com.cinepulse.config;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

@RestController
@RequestMapping("/api/v1/config")
@Profile("!foundation-smoke")
public class BookingWindowController {

    private static final ZoneId DEFAULT_BOOKING_ZONE = ZoneId.of("Asia/Kolkata");

    public record BookingWindowDto(
            int days,
            LocalDate firstDate,
            LocalDate lastDate
    ) {
    }

    private final AppProperties appProperties;
    private final Clock clock;

    public BookingWindowController(AppProperties appProperties, Clock clock) {
        this.appProperties = appProperties;
        this.clock = clock;
    }

    @GetMapping("/booking-window")
    public ResponseEntity<BookingWindowDto> getBookingWindow() {
        int days = Math.max(1, appProperties.booking().advanceBookingDays());
        LocalDate firstDate = LocalDate.now(clock.withZone(DEFAULT_BOOKING_ZONE));
        LocalDate lastDate = firstDate.plusDays(days - 1L);
        return ResponseEntity.ok(new BookingWindowDto(days, firstDate, lastDate));
    }
}
