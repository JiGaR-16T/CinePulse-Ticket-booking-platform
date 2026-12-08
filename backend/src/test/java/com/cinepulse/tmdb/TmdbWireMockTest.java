package com.cinepulse.tmdb;

import com.cinepulse.config.AppProperties;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieDetailDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieSummaryDto;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

class TmdbWireMockTest {

    private WireMockServer wireMock;

    @BeforeEach
    void startWireMock() {
        wireMock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wireMock.start();
    }

    @AfterEach
    void stopWireMock() {
        if (wireMock != null) {
            wireMock.stop();
        }
    }

    private TmdbClient createConfiguredClient() {
        AppProperties props = new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp("MOCK", false, false, "", "", "", "", "", false,
                        "cinepulse_booking_confirmed_v1", 5000, 20000, 120, 10000,
                        "https://graph.facebook.com", true, 5000, 10, true, 30000,
                        List.of(1, 5, 15), 262144, 120),
                new AppProperties.Security("x".repeat(32), "y".repeat(32), Map.of(1, "z".repeat(32)),
                        1, List.of("http://localhost:5173"), List.of("https://localhost"), false,
                        15, 7, 60, 10, 5, 900),
                new AppProperties.Show(25),
                new AppProperties.Tmdb("", "test-v3-key", wireMock.baseUrl(), "https://image.tmdb.org/t/p", 60)
        );
        return new TmdbClient(props, JsonMapper.builder().build());
    }

    @Test
    void fetchesCategoryAndDetailWithIndianCertificationCastPhotosAndRetriesOn429() {
        wireMock.stubFor(get(urlPathEqualTo("/movie/now_playing"))
                .inScenario("rate-limit")
                .whenScenarioStateIs("Started")
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("Recovered"));

        wireMock.stubFor(get(urlPathEqualTo("/movie/now_playing"))
                .inScenario("rate-limit")
                .whenScenarioStateIs("Recovered")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "results": [
                                    {
                                      "id": 9901,
                                      "title": "Kalki Horizon",
                                      "overview": "Sci-fi epic",
                                      "poster_path": "/poster9901.jpg",
                                      "backdrop_path": "/backdrop9901.jpg",
                                      "release_date": "2026-11-20",
                                      "vote_average": 8.4,
                                      "vote_count": 1200,
                                      "original_language": "te",
                                      "genre_ids": [28, 878]
                                    }
                                  ]
                                }
                                """)));

        wireMock.stubFor(get(urlPathEqualTo("/movie/9901"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "id": 9901,
                                  "title": "Kalki Horizon",
                                  "tagline": "Rise of the future",
                                  "overview": "Sci-fi epic",
                                  "poster_path": "/poster9901.jpg",
                                  "backdrop_path": "/backdrop9901.jpg",
                                  "release_date": "2026-11-20",
                                  "runtime": 162,
                                  "vote_average": 8.4,
                                  "vote_count": 1200,
                                  "original_language": "te",
                                  "genres": [{"id": 28, "name": "Action"}],
                                  "spoken_languages": [{"iso_639_1": "te"}, {"iso_639_1": "hi"}],
                                  "credits": {
                                    "crew": [{"id": 10, "name": "Nag Ashwin", "job": "Director", "profile_path": "/dir10.jpg"}],
                                    "cast": [{"id": 11, "name": "Lead Star", "character": "Bhairava", "profile_path": "/cast11.jpg", "order": 0}]
                                  },
                                  "videos": {
                                    "results": [{"site": "YouTube", "type": "Trailer", "key": "dQw4w9WgXcQ"}]
                                  },
                                  "release_dates": {
                                    "results": [
                                      {"iso_3166_1": "IN", "release_dates": [{"certification": "UA 13+"}]}
                                    ]
                                  }
                                }
                                """)));

        TmdbClient client = createConfiguredClient();
        List<TmdbMovieSummaryDto> list = client.getMoviesByCategory("now_playing", 1, "IN");
        assertThat(list).hasSize(1);
        assertThat(list.getFirst().posterUrl()).isEqualTo("https://image.tmdb.org/t/p/w500/poster9901.jpg");
        assertThat(list.getFirst().backdropUrl()).isEqualTo("https://image.tmdb.org/t/p/w1280/backdrop9901.jpg");

        Optional<TmdbMovieDetailDto> detail = client.getMovieDetail(9901L);
        assertThat(detail).isPresent();
        assertThat(detail.get().certification()).isEqualTo("UA 13+");
        assertThat(detail.get().trailerUrl()).isEqualTo("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        assertThat(detail.get().spokenLanguages()).containsExactly("TE", "HI");
        assertThat(detail.get().cast()).hasSize(2);
        assertThat(detail.get().cast().getFirst().roleType()).isEqualTo("DIRECTOR");
        assertThat(detail.get().cast().get(1).profileUrl()).isEqualTo("https://image.tmdb.org/t/p/w185/cast11.jpg");

        wireMock.verify(2, getRequestedFor(urlPathEqualTo("/movie/now_playing")));
    }
}
