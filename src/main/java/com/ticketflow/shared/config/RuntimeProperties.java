package com.ticketflow.shared.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("ticketflow.runtime")
public record RuntimeProperties(
        @NotBlank String instanceName,
        @Min(1) @Max(60) int shutdownGraceSeconds) {
}
