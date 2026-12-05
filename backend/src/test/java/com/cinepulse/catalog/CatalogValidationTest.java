package com.cinepulse.catalog;

import com.cinepulse.common.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogValidationTest {

    @Test
    void urlValidationAllowsHttpAndHttpsOnly() {
        assertThat(CatalogValidation.validateOptionalHttpUrl("  https://cdn.cinepulse.local/poster.jpg ", "posterUrl"))
                .isEqualTo("https://cdn.cinepulse.local/poster.jpg");
        assertThat(CatalogValidation.validateOptionalHttpUrl("http://example.com/trailer", "trailerUrl"))
                .isEqualTo("http://example.com/trailer");
        assertThat(CatalogValidation.validateOptionalHttpUrl("   ", "posterUrl")).isNull();

        for (String bad : new String[]{"javascript:alert(1)", "data:text/html,hi", "/relative/path.jpg", "ftp://files.local/a"}) {
            assertThatThrownBy(() -> CatalogValidation.validateOptionalHttpUrl(bad, "posterUrl"))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void timezoneValidationAllowsIanaRegionsAndRejectsOffsetsAndUnknownIds() {
        assertThat(CatalogValidation.validateIanaRegionZone("Asia/Kolkata")).isEqualTo("Asia/Kolkata");
        assertThat(CatalogValidation.validateIanaRegionZone("America/New_York")).isEqualTo("America/New_York");

        for (String bad : new String[]{"+05:30", "-08:00", "Z", "UTC", "GMT+5", "GMT+05:30", "Mars/Olympus"}) {
            assertThatThrownBy(() -> CatalogValidation.validateIanaRegionZone(bad))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void paginationValidationEnforcesZeroBasedPageAndMaxSizes() {
        CatalogValidation.validatePagination(0, 12);
        CatalogValidation.validatePagination(3, 50);
        CatalogValidation.validatePagination(0, 24, CatalogValidation.MAX_MOVIE_FILTER_PAGE_SIZE);

        assertThatThrownBy(() -> CatalogValidation.validatePagination(-1, 12))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> CatalogValidation.validatePagination(0, 0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> CatalogValidation.validatePagination(0, 51))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> CatalogValidation.validatePagination(0, 25, CatalogValidation.MAX_MOVIE_FILTER_PAGE_SIZE))
                .isInstanceOf(BadRequestException.class);
    }
}
