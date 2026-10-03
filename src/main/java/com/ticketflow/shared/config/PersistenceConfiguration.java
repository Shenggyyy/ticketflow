package com.ticketflow.shared.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("infrastructure")
public class PersistenceConfiguration {

    @Bean(destroyMethod = "close")
    HikariDataSource dataSource(InfrastructureProperties properties) {
        var database = properties.database();
        var config = new HikariConfig();
        config.setJdbcUrl(database.jdbcUrl());
        config.setUsername(database.username());
        config.setPassword(database.password());
        config.setMaximumPoolSize(database.maximumPoolSize());
        config.setMinimumIdle(1);
        config.setConnectionTimeout(3000);
        config.setValidationTimeout(1000);
        config.setInitializationFailTimeout(3000);
        config.setConnectionInitSql("SET time_zone = '+00:00', innodb_lock_wait_timeout = 3");
        config.setPoolName("ticketflow-db");
        return new HikariDataSource(config);
    }
}
