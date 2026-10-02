package com.ticketflow.identity.infrastructure;

import com.ticketflow.identity.application.*;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccessTokenTest {
    @Test
    void verifiesSignatureDeadlineIssuerAudienceAndAccountStatus() {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        var properties = new SecurityProperties(Base64.getEncoder().encodeToString(bytes), "ticketflow", "ticketflow-api", 10, 7, true, List.of(), false, "", "");
        Clock clock = Clock.fixed(Instant.parse("2026-10-02T10:00:00Z"), ZoneOffset.UTC);
        Account account = new Account("1", "user@example.com", "User", "USER");
        var accounts = mock(AccountService.class); when(accounts.active(1)).thenReturn(account);
        var configuration = new TokenConfiguration();
        var key = configuration.jwtSigningKey(properties);
        var encoder = configuration.jwtEncoder(key);
        var decoder = configuration.jwtDecoder(key, properties, clock, accounts);
        var token = new AccessTokens(encoder, properties, clock).issue(account).accessToken();
        assertThat(decoder.decode(token).getSubject()).isEqualTo("1");
        var parts = token.split("\\.");
        String signature = (parts[2].charAt(0) == 'a' ? "b" : "a") + parts[2].substring(1);
        assertThatThrownBy(() -> decoder.decode(parts[0] + "." + parts[1] + "." + signature)).isInstanceOf(JwtException.class);
        for (var claims : List.of(
                claims(clock.instant().minusSeconds(1), "ticketflow", "ticketflow-api"),
                claims(clock.instant().plusSeconds(60), "wrong", "ticketflow-api"),
                claims(clock.instant().plusSeconds(60), "ticketflow", "wrong"))) {
            var invalid = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
            assertThatThrownBy(() -> decoder.decode(invalid)).isInstanceOf(JwtException.class);
        }
        when(accounts.active(1)).thenThrow(com.ticketflow.shared.api.ApiException.unauthenticated());
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> configuration.jwtSigningKey(new SecurityProperties("short", "i", "a", 10, 7, true, List.of(), false, "", "")))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("short");
    }
    private JwtClaimsSet claims(Instant expires, String issuer, String audience) {
        return JwtClaimsSet.builder().subject("1").issuedAt(expires.minusSeconds(600)).expiresAt(expires)
                .issuer(issuer).audience(List.of(audience)).claim("role", "USER").build();
    }
}
