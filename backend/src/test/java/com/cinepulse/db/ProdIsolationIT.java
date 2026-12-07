package com.cinepulse.db;

import com.cinepulse.ticket.DemoTicketBootstrapRunner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies {@code prod} profile uses ONLY {@code classpath:db/migration/common}, creates zero
 * seed users/movies/bookings, and never instantiates {@link DemoTicketBootstrapRunner}.
 */
@SpringBootTest
@ActiveProfiles("prod")
class ProdIsolationIT extends AbstractSpringFoundationIT {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private Environment environment;

    @Test
    void prodProfileExcludesDevMigrationsAndDemoBootstrapRunnerBean() {
        assertThat(applicationContext.getBeansOfType(DemoTicketBootstrapRunner.class)).isEmpty();

        String loc0 = environment.getProperty("spring.flyway.locations[0]");
        String loc1 = environment.getProperty("spring.flyway.locations[1]");
        assertThat(loc0).isEqualTo("classpath:db/migration/common");
        assertThat(loc1).isNull();

        List<String> versions = MIGRATOR_JDBC.queryForList(
                "SELECT version FROM public.flyway_schema_history WHERE success = TRUE ORDER BY installed_rank",
                String.class
        );
        assertThat(versions).doesNotContain("100");

        assertThat(APP_JDBC.queryForObject("SELECT COUNT(*) FROM public.roles", Integer.class)).isEqualTo(2);
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.users WHERE email IN ('admin@cinepulse.local', 'aarav@cinepulse.local')",
                Integer.class
        )).isZero();
        assertThat(APP_JDBC.queryForObject(
                "SELECT COUNT(*) FROM public.bookings WHERE booking_reference LIKE 'CP-DEMO-%'",
                Integer.class
        )).isZero();
    }
}
