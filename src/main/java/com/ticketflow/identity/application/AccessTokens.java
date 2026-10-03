package com.ticketflow.identity.application;

import com.ticketflow.identity.infrastructure.SecurityProperties;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
@Profile("infrastructure")
public class AccessTokens {
    private final JwtEncoder encoder;
    private final SecurityProperties properties;
    private final Clock clock;
    public AccessTokens(JwtEncoder encoder, SecurityProperties properties, Clock clock) {
        this.encoder = encoder; this.properties = properties; this.clock = clock;
    }
    public record AccessToken(String accessToken, String tokenType, long expiresIn, Account user) {
        @Override public String toString() { return "AccessToken[REDACTED]"; }
    }
    public AccessToken issue(Account account) {
        var now = clock.instant();
        var claims = JwtClaimsSet.builder().issuer(properties.issuer()).audience(List.of(properties.audience()))
                .subject(account.id()).issuedAt(now).expiresAt(now.plusSeconds(properties.accessMinutes() * 60L))
                .id(UUID.randomUUID().toString()).claim("role", account.role()).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new AccessToken(token, "Bearer", properties.accessMinutes() * 60L, account);
    }
}
