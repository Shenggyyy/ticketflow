package com.ticketflow.shared.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

@Profile("infrastructure")
@Validated
@ConfigurationProperties("ticketflow.rate-limit")
public record RateLimitProperties(@Min(1) @Max(100000) int authPerMinute,
        @Min(1) @Max(100000) int writesPerMinute, @Min(1) @Max(100000) int maximumKeys) { }
