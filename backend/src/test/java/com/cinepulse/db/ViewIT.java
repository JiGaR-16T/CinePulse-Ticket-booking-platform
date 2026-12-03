package com.cinepulse.db;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.cinepulse.db.SqlAssertions.assertThrowsSqlState;
import static org.assertj.core.api.Assertions.assertThat;

class ViewIT extends AbstractPostgresIT {

    @Test
    void test69_vwCityShowScheduleUsesSecurityInvokerAndIsQueryableByAppOnly() {
        List<String> relOptions = MIGRATOR_JDBC.queryForList(
                """
                SELECT unnest(c.reloptions)
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public'
                  AND c.relname = 'vw_city_show_schedule'
                  AND c.relkind = 'v'
                """,
                String.class
        );
        assertThat(relOptions).contains("security_invoker=true");

        Integer appCount = APP_JDBC.queryForObject("SELECT count(*) FROM vw_city_show_schedule", Integer.class);
        assertThat(appCount).isNotNull();

        assertThrowsSqlState("42501", () -> ROLE_MANAGER_JDBC.queryForObject("SELECT count(*) FROM vw_city_show_schedule", Integer.class));
    }
}
