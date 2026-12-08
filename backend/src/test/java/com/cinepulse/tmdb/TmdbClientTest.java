package com.cinepulse.tmdb;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TmdbClientTest {

    private AppProperties createProps(String token, String apiKey) {
        return new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false,
                        "cinepulse_booking_confirmed_v1", 5000, 20000, 120, 10000,
                        "https://graph.facebook.com", true, 5000, 10, true, 30000,
                        List.of(1, 5, 15), 262144, 120),
                new AppProperties.Security("x".repeat(32), "y".repeat(32), java.util.Map.of(1, "z".repeat(32)),
                        1, List.of("http://localhost:5173"), List.of("https://localhost"), false,
                        15, 7, 60, 10, 5, 900),
                new AppProperties.Show(25),
                new AppProperties.Tmdb(token, apiKey, "https://api.themoviedb.org/3", "https://image.tmdb.org/t/p", 60)
        );
    }

    @Test
    void unconfiguredClientReturnsSafeFallbackWithoutNetworkCalls() {
        TmdbClient client = new TmdbClient(createProps("", ""), JsonMapper.builder().build());

        assertThat(client.isConfigured()).isFalse();
        assertThat(client.getStatus().mode()).isEqualTo("FALLBACK_DEMO");
        assertThat(client.getMoviesByCategory("now_playing", 1, "IN")).isEmpty();
        assertThat(client.searchMovies("Orbit Nine", 1)).isEmpty();
        assertThat(client.getMovieDetail(550L)).isEmpty();
    }

    @Test
    void rejectsInvalidCategoryAndNonPositiveTmdbId() {
        TmdbClient client = new TmdbClient(createProps("", ""), JsonMapper.builder().build());

        assertThatThrownBy(() -> client.getMoviesByCategory("invalid_cat", 1, "IN"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> client.getMovieDetail(0L))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void toStringMasksSecrets() {
        AppProperties.Tmdb tmdb = new AppProperties.Tmdb(
                "secret-bearer-token",
                "secret-api-key",
                "https://api.themoviedb.org/3",
                "https://image.tmdb.org/t/p",
                60
        );
        assertThat(tmdb.isConfigured()).isTrue();
        assertThat(tmdb.toString())
                .doesNotContain("secret-bearer-token")
                .doesNotContain("secret-api-key")
                .contains("configured=true");
    }
}
