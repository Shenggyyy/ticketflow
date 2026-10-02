package com.ticketflow.identity.api;

import com.ticketflow.identity.application.*;
import com.ticketflow.identity.infrastructure.SecurityProperties;
import com.ticketflow.shared.api.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1")
public class AuthController {
    private final AccountService accounts;
    private final AccessTokens tokens;
    private final RefreshSessions sessions;
    private final SecurityProperties properties;
    private final Clock clock;
    public AuthController(AccountService accounts, AccessTokens tokens, RefreshSessions sessions, SecurityProperties properties, Clock clock) {
        this.accounts = accounts; this.tokens = tokens; this.sessions = sessions; this.properties = properties; this.clock = clock;
    }
    public record Registration(@NotBlank @Size(max = 254) String email, @NotNull @Size(min = 12, max = 128) String password,
            @NotBlank @Size(max = 80) String displayName) {
        @Override public String toString() { return "Registration[REDACTED]"; }
    }
    public record Login(@NotBlank @Size(max = 254) String email, @NotNull @Size(min = 1, max = 128) String password) {
        @Override public String toString() { return "Login[REDACTED]"; }
    }
    @GetMapping("/auth/csrf")
    Map<String, String> csrf(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }
    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    Account register(@Valid @RequestBody Registration request) {
        return accounts.register(request.email(), request.password(), request.displayName());
    }
    @PostMapping("/auth/login")
    AccessTokens.AccessToken login(@Valid @RequestBody Login request, HttpServletResponse response) {
        Account account = accounts.authenticate(request.email(), request.password());
        var grant = sessions.start(account); cookie(response, grant.token(), Duration.between(clock.instant(), grant.expiresAt()));
        response.setHeader("Cache-Control", "no-store");
        return tokens.issue(account);
    }
    @PostMapping("/auth/refresh")
    AccessTokens.AccessToken refresh(@CookieValue(name = "refresh_token", required = false) String token, HttpServletResponse response) {
        var grant = sessions.rotate(token);
        if (grant == null) { cookie(response, "", Duration.ZERO); throw ApiException.unauthenticated(); }
        cookie(response, grant.token(), Duration.between(clock.instant(), grant.expiresAt()));
        response.setHeader("Cache-Control", "no-store"); return tokens.issue(grant.account());
    }
    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@CookieValue(name = "refresh_token", required = false) String token, HttpServletResponse response) {
        sessions.logout(token); cookie(response, "", Duration.ZERO);
    }
    @GetMapping("/me")
    Account me(@AuthenticationPrincipal Jwt jwt) { return accounts.active(Long.parseLong(jwt.getSubject())); }
    private void cookie(HttpServletResponse response, String value, Duration duration) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("refresh_token", value)
                .httpOnly(true).secure(properties.secureCookies()).sameSite("Strict").path("/api/v1/auth").maxAge(duration).build().toString());
    }
}
