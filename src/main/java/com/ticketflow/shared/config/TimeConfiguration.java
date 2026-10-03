package com.ticketflow.shared.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
public class TimeConfiguration {
    @Bean @Profile("!infrastructure") Clock clock() { return Clock.systemUTC(); }
    @Bean @Profile("infrastructure") Clock databaseClock(JdbcTemplate jdbc) { return new DatabaseClock(jdbc, java.time.ZoneOffset.UTC); }
}
