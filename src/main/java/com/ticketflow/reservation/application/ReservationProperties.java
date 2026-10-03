package com.ticketflow.reservation.application;

import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

@Validated
@Profile("infrastructure")
@ConfigurationProperties("ticketflow.reservation")
public record ReservationProperties(@DefaultValue("10") @Min(1) @Max(30) int holdMinutes,
        @DefaultValue("15000") @Min(10000) @Max(30000) long cleanupDelayMs) { }
