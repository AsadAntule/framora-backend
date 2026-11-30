package com.framora.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.net.URI;

@Configuration
public class DatabaseConfig {

    private static final Logger log = LoggerFactory.getLogger(DatabaseConfig.class);

    /**
     * If Render or another cloud provider supplies a DATABASE_URL environment variable
     * (e.g. postgres://user:pass@host:5432/db), convert it into a standard JDBC DataSource.
     */
    @Bean
    @Primary
    @ConditionalOnExpression("environment.containsProperty('DATABASE_URL') && !environment.getProperty('DATABASE_URL').isEmpty()")
    public DataSource cloudPostgresDataSource() {
        String databaseUrl = System.getenv("DATABASE_URL");
        if (databaseUrl == null || databaseUrl.isBlank()) {
            databaseUrl = System.getProperty("DATABASE_URL");
        }
        log.info("Detected cloud DATABASE_URL, configuring PostgreSQL DataSource...");
        try {
            URI uri = new URI(databaseUrl);
            String userInfo = uri.getUserInfo();
            String username = null;
            String password = null;
            if (userInfo != null && userInfo.contains(":")) {
                String[] parts = userInfo.split(":", 2);
                username = parts[0];
                password = parts[1];
            } else if (userInfo != null) {
                username = userInfo;
            }

            String host = uri.getHost();
            int port = uri.getPort() == -1 ? 5432 : uri.getPort();
            String path = uri.getPath();

            String jdbcUrl = "jdbc:postgresql://" + host + ":" + port + path;
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(jdbcUrl);
            if (username != null) {
                config.setUsername(username);
            }
            if (password != null) {
                config.setPassword(password);
            }
            config.setDriverClassName("org.postgresql.Driver");
            log.info("Successfully configured cloud PostgreSQL DataSource for {}:{}", host, port);
            return new HikariDataSource(config);
        } catch (Exception e) {
            log.error("Failed to parse DATABASE_URL: {}", databaseUrl, e);
            throw new IllegalStateException("Could not configure cloud DataSource from DATABASE_URL", e);
        }
    }
}
