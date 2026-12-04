package com.cinepulse.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;

/**
 * Dual-DataSource isolation configuration:
 * <ul>
 *   <li>Primary {@code dataSource} ({@code cinepulse_app}) for JPA and normal runtime queries.</li>
 *   <li>Secondary {@code roleManagerDataSource} ({@code cinepulse_role_manager}) restricted strictly to {@code com.cinepulse.user}.</li>
 * </ul>
 * Flyway configures and runs cleanly on its own migrator properties without exposing a migrator {@code DataSource} bean.
 */
@Configuration
@Profile("!foundation-smoke")
public class DataSourceConfig {

    private static final String TIMEOUT_INIT_SQL = "SET statement_timeout = 5000; SET lock_timeout = 5000;";

    @Bean
    @Primary
    @ConfigurationProperties("spring.datasource")
    public DataSourceProperties primaryDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean(name = "dataSource")
    @Primary
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource dataSource(
            @Qualifier("primaryDataSourceProperties") DataSourceProperties properties
    ) {
        HikariDataSource ds = properties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
        if (!StringUtils.hasText(ds.getPoolName())) {
            ds.setPoolName("cinepulse-app-pool");
        }
        if (ds.getMaximumPoolSize() <= 0) {
            ds.setMaximumPoolSize(20);
        }
        if (ds.getMinimumIdle() < 0) {
            ds.setMinimumIdle(5);
        }
        if (ds.getConnectionTimeout() <= 0) {
            ds.setConnectionTimeout(5000L);
        }
        if (!StringUtils.hasText(ds.getConnectionInitSql())) {
            ds.setConnectionInitSql(TIMEOUT_INIT_SQL);
        }
        return ds;
    }

    @Bean(name = "jdbcTemplate")
    @Primary
    public JdbcTemplate jdbcTemplate(@Qualifier("dataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean
    @ConfigurationProperties("cinepulse.role-manager-datasource")
    public RoleManagerDataSourceProperties roleManagerDataSourceProperties() {
        return new RoleManagerDataSourceProperties();
    }

    @Bean(name = "roleManagerDataSource")
    public HikariDataSource roleManagerDataSource(
            @Qualifier("roleManagerDataSourceProperties") RoleManagerDataSourceProperties props
    ) {
        if (!StringUtils.hasText(props.getUrl())
                || !StringUtils.hasText(props.getUsername())
                || !StringUtils.hasText(props.getPassword())) {
            throw new IllegalStateException(
                    "ROLE_MANAGER_DB_URL, ROLE_MANAGER_DB_USER, and ROLE_MANAGER_DB_PASSWORD must be configured"
            );
        }
        HikariDataSource ds = new HikariDataSource();
        ds.setPoolName("cinepulse-role-manager-pool");
        ds.setJdbcUrl(props.getUrl());
        ds.setUsername(props.getUsername());
        ds.setPassword(props.getPassword());
        ds.setMaximumPoolSize(props.getMaximumPoolSize() > 0 ? props.getMaximumPoolSize() : 3);
        ds.setMinimumIdle(Math.max(0, props.getMinimumIdle()));
        ds.setConnectionTimeout(props.getConnectionTimeout() > 0 ? props.getConnectionTimeout() : 5000L);
        ds.setConnectionInitSql(TIMEOUT_INIT_SQL);
        return ds;
    }

    @Bean(name = "roleManagerJdbcTemplate")
    public JdbcTemplate roleManagerJdbcTemplate(
            @Qualifier("roleManagerDataSource") DataSource roleManagerDataSource
    ) {
        return new JdbcTemplate(roleManagerDataSource);
    }

    public static class RoleManagerDataSourceProperties {
        private String url;
        private String username;
        private String password;
        private int maximumPoolSize = 3;
        private int minimumIdle = 1;
        private long connectionTimeout = 5000L;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getMaximumPoolSize() {
            return maximumPoolSize;
        }

        public void setMaximumPoolSize(int maximumPoolSize) {
            this.maximumPoolSize = maximumPoolSize;
        }

        public int getMinimumIdle() {
            return minimumIdle;
        }

        public void setMinimumIdle(int minimumIdle) {
            this.minimumIdle = minimumIdle;
        }

        public long getConnectionTimeout() {
            return connectionTimeout;
        }

        public void setConnectionTimeout(long connectionTimeout) {
            this.connectionTimeout = connectionTimeout;
        }
    }
}
