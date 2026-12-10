package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DevSeedMigrationIT extends AbstractDevSeedIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private Environment environment;

    @Test
    void devProfileLoadsCommonAndDevLocationsAndSatisfiesSpec113Quantities() throws Exception {
        assertThat(environment.getProperty("spring.flyway.locations[0]"))
                .isEqualTo("classpath:db/migration/common");
        assertThat(environment.getProperty("spring.flyway.locations[1]"))
                .isEqualTo("classpath:db/migration/dev");

        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.roles", Integer.class)).isEqualTo(2);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.cities", Integer.class)).isEqualTo(14);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.cities WHERE is_popular = TRUE", Integer.class))
                .isEqualTo(7);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.cities WHERE name = 'Aurangabad'", Integer.class))
                .isEqualTo(2);

        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.genres", Integer.class)).isEqualTo(8);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.languages", Integer.class)).isEqualTo(11);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.formats", Integer.class)).isEqualTo(4);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.seat_categories", Integer.class)).isEqualTo(4);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.movies", Integer.class)).isEqualTo(43);

        Integer castCount = DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.movie_cast", Integer.class);
        assertThat(castCount).isGreaterThanOrEqualTo(48);

        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.theaters", Integer.class))
                .isGreaterThanOrEqualTo(42);
        Integer screenCount = DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.screens", Integer.class);
        assertThat(screenCount).isGreaterThanOrEqualTo(84);

        List<Integer> seatsPerScreen = DEV_APP_JDBC.queryForList(
                "SELECT COUNT(*) FROM public.seats GROUP BY screen_id",
                Integer.class
        );
        assertThat(seatsPerScreen).hasSize(screenCount).allSatisfy(cnt -> assertThat(cnt).isIn(40, 96));

        Integer expandedReviewCount = DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.reviews", Integer.class);
        assertThat(expandedReviewCount).isGreaterThanOrEqualTo(80);

        Integer showCount = DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.shows", Integer.class);
        assertThat(showCount).isGreaterThanOrEqualTo(60);

        // Every show must have 96 materialized show_seats matching PricingService ROUND(base_price * mult, 2)
        Integer mismatchedPrices = DEV_APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.show_seats ss
                INNER JOIN public.shows sh ON sh.id = ss.show_id
                INNER JOIN public.seats s ON s.id = ss.seat_id
                INNER JOIN public.seat_categories sc ON sc.id = s.seat_category_id
                WHERE ss.price <> ROUND(sh.base_price * sc.default_multiplier, 2)
                """,
                Integer.class
        );
        assertThat(mismatchedPrices).isZero();

        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.coupons", Integer.class)).isEqualTo(7);
        Integer reviewCount = DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.reviews", Integer.class);
        assertThat(reviewCount).isGreaterThanOrEqualTo(80);
        assertThat(DEV_APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.users", Integer.class)).isEqualTo(13);

        // Assert DB trigger kept movies.rating & votes_count strictly synced with reviews
        Integer reviewSyncMismatches = DEV_APP_JDBC.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.movies m
                LEFT JOIN (
                    SELECT movie_id,
                           COALESCE(ROUND(AVG(rating)::numeric, 1), 0.0) AS exp_rating,
                           COUNT(*) AS exp_votes
                    FROM public.reviews
                    GROUP BY movie_id
                ) agg ON agg.movie_id = m.id
                WHERE m.rating <> COALESCE(agg.exp_rating, 0.0)
                   OR m.votes_count <> COALESCE(agg.exp_votes, 0)
                """,
                Integer.class
        );
        assertThat(reviewSyncMismatches).isZero();

        // Check derived 20+2 NOW_SHOWING precedence & 2 COMING_SOON BOTH without and with cityId (Mumbai)
        Long mumbaiId = DEV_APP_JDBC.queryForObject(
                "SELECT id FROM public.cities WHERE name = 'Mumbai' AND state = 'Maharashtra'",
                Long.class
        );
        assertCatalogStatusBreakdown(null);
        assertCatalogStatusBreakdown(mumbaiId);
    }

    private void assertCatalogStatusBreakdown(Long cityId) throws Exception {
        var nowReq = get("/api/v1/movies/filter")
                .param("status", "NOW_SHOWING")
                .param("page", "0")
                .param("size", "50");
        var soonReq = get("/api/v1/movies/filter")
                .param("status", "COMING_SOON")
                .param("page", "0")
                .param("size", "50");
        if (cityId != null) {
            nowReq.param("cityId", String.valueOf(cityId));
            soonReq.param("cityId", String.valueOf(cityId));
        }

        MvcResult nowRes = mockMvc.perform(nowReq).andExpect(status().isOk()).andReturn();
        JsonNode nowJson = jsonMapper.readTree(nowRes.getResponse().getContentAsString());
        assertThat(nowJson.get("totalElements").asInt()).isEqualTo(30);

        List<String> nowTitles = new java.util.ArrayList<>();
        for (JsonNode card : nowJson.get("content")) {
            nowTitles.add(card.get("title").asString());
            assertThat(card.get("derivedStatus").asString()).isEqualTo("NOW_SHOWING");
        }
        assertThat(nowTitles).contains("Alpha", "Interstellar", "Pushpa: The Rule", "Venom");

        MvcResult soonRes = mockMvc.perform(soonReq).andExpect(status().isOk()).andReturn();
        JsonNode soonJson = jsonMapper.readTree(soonRes.getResponse().getContentAsString());
        assertThat(soonJson.get("totalElements").asInt()).isEqualTo(13);

        List<String> soonTitles = new java.util.ArrayList<>();
        for (JsonNode card : soonJson.get("content")) {
            soonTitles.add(card.get("title").asString());
            assertThat(card.get("derivedStatus").asString()).isEqualTo("COMING_SOON");
        }
        assertThat(soonTitles).contains("AdalBadal", "Avengers Doomsday", "Vision Quest");
    }
}
