package com.ticketflow.identity.infrastructure;

import java.util.List;
import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

@Validated
@Profile("infrastructure")
@ConfigurationProperties("ticketflow.security")
public record SecurityProperties(String jwtKey, @NotBlank String issuer, @NotBlank String audience,
        @Min(1) @Max(30) int accessMinutes, @Min(1) @Max(30) int refreshDays,
        boolean secureCookies, List<String> allowedOrigins,
        boolean adminBootstrapEnabled, String adminEmail, String adminPassword) {
    @Override public String toString() { return "SecurityProperties[credentials=REDACTED]"; }
}
