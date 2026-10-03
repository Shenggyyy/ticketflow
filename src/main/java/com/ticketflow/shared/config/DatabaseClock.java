package com.ticketflow.shared.config;

import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** One UTC authority; UTC_TIMESTAMP is read anew when a guarded transition checks its deadline. */
public final class DatabaseClock extends Clock {
    private final JdbcTemplate jdbc;
    private final ZoneId zone;
    public DatabaseClock(JdbcTemplate jdbc, ZoneId zone) { this.jdbc=jdbc; this.zone=zone; }
    @Override public ZoneId getZone() { return zone; }
    @Override public Clock withZone(ZoneId zone) { return new DatabaseClock(jdbc,zone); }
    @Override public Instant instant() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).toInstant(ZoneOffset.UTC);
    }
}
