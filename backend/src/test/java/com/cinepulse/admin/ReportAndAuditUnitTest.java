package com.cinepulse.admin;

import com.cinepulse.admin.ReportDtos.ExportReportType;
import com.cinepulse.common.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportAndAuditUnitTest {

    private final PlatformTransactionManager noopTxManager = new PlatformTransactionManager() {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
        }

        @Override
        public void rollback(TransactionStatus status) {
        }
    };

    @Test
    void csvWriterWritesBomFreeUtf8Rfc4180DotDecimalsAndSingleFormulaNeutralizationPrefix() {
        byte[] bytes = CsvExportWriter.writeCsv(
                List.of("col_a", "col_b", "col_c", "amount"),
                List.of(
                        List.of("=HYPERLINK(\"http://evil\",\"click\")", "+SUM(1,2)", "-1+2", "@CMD"),
                        List.of("Hello, \"World\"\nLine2", "Safe Text", "", CsvExportWriter.formatDecimal(new BigDecimal("1234.5"))),
                        List.of(CsvExportWriter.formatText("=TEST"), CsvExportWriter.formatText(null), "0", CsvExportWriter.formatDecimal(null))
                )
        );

        // BOM-free UTF-8 check
        assertThat(bytes.length).isGreaterThan(3);
        assertThat(bytes[0] & 0xFF).isNotEqualTo(0xEF);

        String csv = new String(bytes, StandardCharsets.UTF_8);
        String[] lines = csv.split("\r\n");
        assertThat(lines).hasSize(4);
        assertThat(lines[0]).isEqualTo("col_a,col_b,col_c,amount");
        assertThat(lines[1]).isEqualTo("\"'=HYPERLINK(\"\"http://evil\"\",\"\"click\"\")\",\"'+SUM(1,2)\",'-1+2,'@CMD");
        assertThat(lines[2]).isEqualTo("\"Hello, \"\"World\"\"\nLine2\",Safe Text,,1234.50");
        assertThat(lines[3]).isEqualTo("'=TEST,,0,0.00");
    }

    @Test
    @SuppressWarnings("unchecked")
    void auditSanitizerRemovesSensitiveKeysRecursivelyAndRedactsBearerOrRawPhoneStrings() {
        AuditLogQueryService service = new AuditLogQueryService(new JdbcTemplate(), JsonMapper.builder().build(), noopTxManager);

        String rawJson = """
                {
                  "reason": "Manual retry using Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig for +919876543210",
                  "leaseToken": "secret-lease-123",
                  "lease_token": "secret-lease-456",
                  "appSecret": "meta-app-secret",
                  "password": "plain-password",
                  "authorization": "Bearer abc.def.ghi",
                  "nested": {
                    "accessToken": "tok-123",
                    "refresh_token": "ref-456",
                    "safeField": "ok",
                    "items": [
                      {"webhookSecret": "wh-sec", "status": "SENT"}
                    ]
                  }
                }
                """;

        Map<String, Object> sanitized = service.sanitizeDetails(rawJson);

        assertThat(sanitized).containsOnlyKeys("reason", "nested");
        assertThat((String) sanitized.get("reason"))
                .doesNotContain("eyJhbGciOiJIUzI1NiJ9")
                .doesNotContain("+919876543210")
                .contains("[REDACTED]");

        Map<String, Object> nested = (Map<String, Object>) sanitized.get("nested");
        assertThat(nested).containsOnlyKeys("safeField", "items");
        assertThat(nested.get("safeField")).isEqualTo("ok");

        List<Map<String, Object>> items = (List<Map<String, Object>>) nested.get("items");
        assertThat(items).hasSize(1);
        assertThat(items.getFirst()).containsExactlyEntriesOf(Map.of("status", "SENT"));
    }

    @Test
    void auditSanitizerRejectsMalformedJsonGracefullyAndHandlesBlank() {
        AuditLogQueryService service = new AuditLogQueryService(new JdbcTemplate(), JsonMapper.builder().build(), noopTxManager);

        assertThat(service.sanitizeDetails(null)).isNull();
        assertThat(service.sanitizeDetails("   ")).isNull();
        assertThat(service.sanitizeDetails("{not-valid-json Bearer secretTok +919876543210"))
                .containsKey("summary")
                .satisfies(map -> assertThat((String) map.get("summary"))
                        .doesNotContain("secretTok")
                        .doesNotContain("+919876543210"));
    }

    @Test
    void reportServiceRejectsInvertedDateRangesExcessiveRangesInvalidCityAndUnknownExportTypes() {
        ReportService service = new ReportService(new JdbcTemplate(), noopTxManager);

        assertThatThrownBy(() -> service.getDashboardStats(
                LocalDate.of(2026, 6, 10), LocalDate.of(2026, 6, 1), null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("from date must not be after to date");

        assertThatThrownBy(() -> service.getDashboardStats(
                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 5), null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("366 days");

        assertThatThrownBy(() -> service.getShowsRevenueReport(
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 5), 0L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("cityId");

        assertThatThrownBy(() -> service.exportReportCsv(
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 5), null, "UNKNOWN_REPORT"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("SHOWS_REVENUE");

        assertThat(ExportReportType.values()).containsExactlyInAnyOrder(
                ExportReportType.SHOWS_REVENUE,
                ExportReportType.OCCUPANCY,
                ExportReportType.MOVIES_REVENUE
        );
    }
}
