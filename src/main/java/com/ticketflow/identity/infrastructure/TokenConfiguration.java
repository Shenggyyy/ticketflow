package com.ticketflow.identity.infrastructure;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.ticketflow.identity.application.AccountService;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;

@Configuration(proxyBeanMethods = false)
@Profile("infrastructure")
public class TokenConfiguration {
    @Bean
    SecretKeySpec jwtSigningKey(SecurityProperties properties) {
        byte[] key;
        try { key = Base64.getDecoder().decode(properties.jwtKey()); }
        catch (RuntimeException invalid) { throw new IllegalStateException("JWT_KEY must be a Base64 encoded random key of at least 32 bytes"); }
        if (key.length < 32) throw new IllegalStateException("JWT_KEY must contain at least 32 random bytes");
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKeySpec key) { return new NimbusJwtEncoder(new ImmutableSecret<>(key)); }

    @Bean
    JwtDecoder jwtDecoder(SecretKeySpec key, SecurityProperties properties, Clock clock, AccountService accounts) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        var timestamp = new JwtTimestampValidator(Duration.ZERO);
        timestamp.setClock(clock);
        OAuth2TokenValidator<Jwt> policy = jwt -> {
            try {
                long id = Long.parseLong(jwt.getSubject());
                var account = accounts.active(id);
                if (id <= 0 || jwt.getExpiresAt() == null || jwt.getIssuedAt() == null
                        || !jwt.getAudience().contains(properties.audience())
                        || !account.role().equals(jwt.getClaimAsString("role"))) throw new IllegalArgumentException();
                return OAuth2TokenValidatorResult.success();
            } catch (com.ticketflow.shared.api.ApiException | IllegalArgumentException invalid) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid access token", null));
            }
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamp, new JwtIssuerValidator(properties.issuer()), policy));
        return decoder;
    }
}
