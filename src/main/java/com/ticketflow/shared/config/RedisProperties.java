package com.ticketflow.shared.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

@Profile("infrastructure")
@Validated
@ConfigurationProperties("ticketflow.redis")
public record RedisProperties(
        @NotBlank @Pattern(regexp = "[a-zA-Z0-9.-]+") String host,
        @Min(1) @Max(65535) int port,
        @NotBlank String password,
        @Min(100) @Max(5000) int connectTimeoutMillis,
        @Min(100) @Max(5000) int commandTimeoutMillis) {

    @Override
    public String toString() {
        return "RedisProperties[credentials=REDACTED]";
    }
}
