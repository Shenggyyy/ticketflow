package com.ticketflow.identity.infrastructure;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.cors.*;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {
    @Bean
    @Profile("!infrastructure")
    SecurityFilterChain bootstrapSecurity(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers("/actuator/health").permitAll().anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint((q, s, e) -> error(q, s, 401, "UNAUTHENTICATED"))
                        .accessDeniedHandler((q, s, e) -> error(q, s, 403, "FORBIDDEN"))).build();
    }

    @Bean
    @Profile("infrastructure")
    SecurityFilterChain apiSecurity(HttpSecurity http, SecurityProperties properties, Environment environment,
            com.ticketflow.shared.api.RateLimitProperties rateLimits) throws Exception {
        boolean local = environment.acceptsProfiles(org.springframework.core.env.Profiles.of("local"))
                && !environment.acceptsProfiles(org.springframework.core.env.Profiles.of("production"));
        if (!properties.secureCookies() && !local) throw new IllegalStateException("Insecure cookies are allowed only in the local profile");
        if (properties.adminBootstrapEnabled() && !local) throw new IllegalStateException("Administrator bootstrap is local only");
        var csrfRepository = new CookieCsrfTokenRepository();
        csrfRepository.setCookieCustomizer(cookie -> cookie.httpOnly(true).secure(properties.secureCookies()).sameSite("Strict").path("/api/v1/auth"));
        var authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("role"); authorities.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter(); converter.setJwtGrantedAuthoritiesConverter(authorities);
        var cors = new CorsConfiguration();
        var origins = properties.allowedOrigins() == null ? List.<String>of() : properties.allowedOrigins();
        for (String origin : origins) {
            if (origin.contains("*") || !(origin.startsWith("https://") || local && origin.matches("http://(localhost|127\\.0\\.0\\.1)(:[0-9]+)?")))
                throw new IllegalStateException("CORS requires explicit HTTPS origins or local loopback origins");
        }
        cors.setAllowedOrigins(origins); cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET", "POST", "DELETE", "PUT", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-XSRF-TOKEN", "Idempotency-Key", "X-Request-ID"));
        cors.setExposedHeaders(List.of("X-Request-ID", "Retry-After"));
        var source = new UrlBasedCorsConfigurationSource(); source.registerCorsConfiguration("/api/**", cors);
        var corsFilter = new org.springframework.web.filter.CorsFilter(source);
        corsFilter.setCorsProcessor(new DefaultCorsProcessor() {
            @Override protected void rejectRequest(org.springframework.http.server.ServerHttpResponse response) throws IOException {
                response.setStatusCode(org.springframework.http.HttpStatus.FORBIDDEN);
                response.getHeaders().setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
                String id = response.getHeaders().getFirst("X-Request-ID");
                response.getBody().write(("{\"code\":\"FORBIDDEN_ORIGIN\",\"message\":\"Origin denied\",\"requestId\":\"" + id + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        });
        return http.cors(c -> c.disable())
                .addFilterBefore(corsFilter, org.springframework.security.web.csrf.CsrfFilter.class)
                .addFilterAfter(new com.ticketflow.shared.api.RequestRateLimitFilter(rateLimits), org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class)
                .csrf(c -> c.csrfTokenRepository(csrfRepository).requireCsrfProtectionMatcher(request ->
                        com.ticketflow.shared.api.RequestPaths.application(request).startsWith("/api/v1/auth/") && !List.of("GET", "HEAD", "OPTIONS", "TRACE").contains(request.getMethod())))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf", "/api/v1/events", "/api/v1/events/*", "/api/v1/events/*/sessions", "/api/v1/sessions/*/seats").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/me", "/api/v1/me/**", "/api/v1/holds", "/api/v1/holds/*", "/api/v1/orders", "/api/v1/orders/*", "/api/v1/payments/*/*", "/api/v1/tickets/*", "/api/v1/tickets/*/qr").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint((q, s, e) -> error(q, s, 401, "UNAUTHENTICATED"))
                        .accessDeniedHandler((q, s, e) -> error(q, s, 403, "FORBIDDEN")))
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint((q, s, e) -> error(q, s, 401, "INVALID_TOKEN")))
                .build();
    }

    private static void error(HttpServletRequest request, HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status); response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"Request denied\",\"requestId\":\"" + request.getAttribute("requestId") + "\"}");
    }
}
