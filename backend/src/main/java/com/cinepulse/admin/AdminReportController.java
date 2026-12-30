package com.cinepulse.admin;

import com.cinepulse.admin.ReportDtos.OccupancyReportDto;
import com.cinepulse.admin.ReportDtos.ShowsRevenueReportDto;
import com.cinepulse.admin.ReportService.CsvExportResult;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * Administrator fan-out-safe analytical reports and CSV export endpoints
 * ({@code /api/v1/admin/reports/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/reports")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminReportController {

    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReportService reportService;

    public AdminReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/shows-revenue")
    public ResponseEntity<ShowsRevenueReportDto> getShowsRevenue(
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "cityId", required = false) Long cityId
    ) {
        return ResponseEntity.ok(reportService.getShowsRevenueReport(from, to, cityId));
    }

    @GetMapping("/occupancy")
    public ResponseEntity<OccupancyReportDto> getOccupancy(
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "cityId", required = false) Long cityId
    ) {
        return ResponseEntity.ok(reportService.getOccupancyReport(from, to, cityId));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "cityId", required = false) Long cityId,
            @RequestParam(name = "reportType", required = false) String reportType,
            @RequestParam(name = "type", required = false) String type
    ) {
        String selectedType = reportType != null ? reportType : type;
        CsvExportResult result = reportService.exportReportCsv(from, to, cityId, selectedType);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(ContentDisposition.attachment().filename(result.filename()).build());
        return ResponseEntity.ok()
                .headers(headers)
                .body(result.content());
    }
}
