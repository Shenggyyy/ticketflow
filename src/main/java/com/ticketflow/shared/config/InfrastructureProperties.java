package com.ticketflow.shared.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

@Profile("infrastructure")
@Validated
@ConfigurationProperties("ticketflow.infrastructure")
public record InfrastructureProperties(@NotNull @Valid Database database) {

    public record Database(
            @NotBlank @Pattern(regexp = "[a-zA-Z0-9.-]+") String host,
            @Min(1) @Max(65535) int port,
            @NotBlank @Pattern(regexp = "[a-zA-Z][a-zA-Z0-9_]{0,63}") String name,
            @NotBlank String username,
            @NotBlank String password,
            @Min(1) @Max(100) int maximumPoolSize) {

        public String jdbcUrl() {
            return "jdbc:mysql://" + host + ":" + port + "/" + name
                    + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&preserveInstants=true"
                    + "&connectTimeout=3000&socketTimeout=5000";
        }

        @Override
        public String toString() {
            return "Database[credentials=REDACTED]";
        }
    }
}
