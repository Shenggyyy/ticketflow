package com.ticketflow.identity;

import com.ticketflow.identity.application.*;
import com.ticketflow.support.DatabaseIntegrationTest;
import jakarta.servlet.http.Cookie;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(IdentityIT.Probes.class)
@ExtendWith(OutputCaptureExtension.class)
class IdentityIT extends DatabaseIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired AccountService accounts;
    @Autowired AccessTokens access;
    @Autowired RefreshSessions refresh;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    private static final String PASSWORD = "synthetic-long-password";

    @TestConfiguration(proxyBeanMethods = false)
    static class Probes {
        @Bean Probe probe() { return new Probe(); }
    }
    @RestController
    static class Probe {
        @GetMapping("/api/v1/admin/probe") Map<String, Boolean> admin() { return Map.of("allowed", true); }
    }

    @Test
    void registrationValidatesNormalizesRejectsElevationAndHandlesDuplicates() throws Exception {
        String email = email();
        String body = json.writeValueAsString(Map.of("email", email.toUpperCase(), "password", PASSWORD, "displayName", " User "));
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("USER")).andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_EXISTS"));
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email(), "password", PASSWORD, "displayName", "User", "role", "ADMIN"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"invalid\",\"password\":\"short\",\"displayName\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void concurrentApiRegistrationCreatesExactlyOneUser() throws Exception {
        String email = email();
        String body = json.writeValueAsString(Map.of("email", email, "password", PASSWORD, "displayName", "User"));
        var gate = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 2; i++) calls.add(executor.submit(() -> {
                gate.await();
                return mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                        .andReturn().getResponse().getStatus();
            }));
            gate.countDown();
            assertThat(List.of(calls.get(0).get(10, TimeUnit.SECONDS), calls.get(1).get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email_normalized=?", Integer.class, email)).isEqualTo(1);
    }

    @Test
    void credentialsAndDisabledAccountsFailUniformlyWithoutSecretOutput(CapturedOutput output) throws Exception {
        var account = user();
        for (String email : List.of(account.email(), email())) {
            login(email, "incorrect-password").andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                    .andExpect(jsonPath("$.message").value("Authentication failed"));
        }
        jdbc.update("UPDATE users SET status='DISABLED' WHERE id=?", account.id());
        login(account.email(), PASSWORD).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        assertThat(output.getAll()).doesNotContain(PASSWORD, "incorrect-password", "password_hash=");
    }

    @Test
    void resourceServerAuthenticatesRejectsTamperingAndAppliesDefaultDenyAndRbac() throws Exception {
        var account = user();
        String token = access.issue(account).accessToken();
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(account.id())).andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer broken")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/probe").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/unknown").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        Account admin = accounts.bootstrapAdmin(email(), PASSWORD);
        mvc.perform(get("/api/v1/admin/probe").header("Authorization", "Bearer " + access.issue(admin).accessToken())).andExpect(status().isOk());
        jdbc.update("UPDATE users SET status='DISABLED' WHERE id=?", account.id());
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    }

    @Test
    void browserCsrfCookieFlowAndOriginPolicyProtectEveryAuthWrite() throws Exception {
        var account = user();
        String body = json.writeValueAsString(Map.of("email", account.email(), "password", PASSWORD));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        var csrfResponse = mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        Cookie csrfCookie = cookie(csrfResponse.getHeaders("Set-Cookie"), "XSRF-TOKEN");
        String csrfToken = json.readTree(csrfResponse.getContentAsString()).get("token").asString();
        var signedIn = mvc.perform(post("/api/v1/auth/login").cookie(csrfCookie).header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(signedIn.getHeaders("Set-Cookie")).anySatisfy(header -> assertThat(header)
                .startsWith("refresh_token=").contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth"));
        Cookie refreshCookie = cookie(signedIn.getHeaders("Set-Cookie"), "refresh_token");
        mvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie, csrfCookie).header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk());
        mvc.perform(options("/api/v1/auth/login").header("Origin", "https://untrusted.example")
                .header("Access-Control-Request-Method", "POST")).andExpect(status().isForbidden());
    }

    @Test
    void rotatesHashedSessionsAndReplayRevokesTheEntireFamily() throws Exception {
        var account = user();
        var first = login(account.email(), PASSWORD).andExpect(status().isOk()).andReturn().getResponse();
        Cookie old = cookie(first.getHeaders("Set-Cookie"), "refresh_token");
        String stored = jdbc.queryForObject("SELECT token_hash FROM refresh_sessions WHERE user_id=?", String.class, account.id());
        assertThat(stored).hasSize(64).isNotEqualTo(old.getValue());
        var rotated = mvc.perform(post("/api/v1/auth/refresh").with(csrf()).cookie(old)).andExpect(status().isOk()).andReturn().getResponse();
        Cookie next = cookie(rotated.getHeaders("Set-Cookie"), "refresh_token");
        assertThat(next.getValue()).isNotEqualTo(old.getValue());
        mvc.perform(post("/api/v1/auth/refresh").with(csrf()).cookie(old)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").with(csrf()).cookie(next)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_sessions WHERE user_id=? AND revoked_at IS NULL", Integer.class, account.id())).isZero();
    }

    @Test
    void concurrentRotationHasOneWinnerAndReplayInvalidatesItsReplacement() throws Exception {
        var grant = refresh.start(user());
        var gate = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Future<RefreshSessions.Grant>> calls = new ArrayList<>();
            for (int i = 0; i < 2; i++) calls.add(executor.submit(() -> { gate.await(); return refresh.rotate(grant.token()); }));
            gate.countDown();
            var results = Arrays.asList(calls.get(0).get(10, TimeUnit.SECONDS), calls.get(1).get(10, TimeUnit.SECONDS));
            assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(1);
            assertThat(refresh.rotate(results.stream().filter(Objects::nonNull).findFirst().orElseThrow().token())).isNull();
        }
    }

    @Test
    void expiryAndLogoutRevokeRefreshWithoutExtendingTheFamilyDeadline() throws Exception {
        var account = user();
        var grant = refresh.start(account);
        var rotated = refresh.rotate(grant.token());
        assertThat(rotated.expiresAt()).isEqualTo(grant.expiresAt());
        jdbc.update("UPDATE refresh_families SET expires_at='2000-01-01 00:00:00' WHERE user_id=?", account.id());
        assertThat(refresh.rotate(rotated.token())).isNull();
        var other = refresh.start(user());
        mvc.perform(post("/api/v1/auth/logout").with(csrf()).cookie(new Cookie("refresh_token", other.token()))).andExpect(status().isNoContent());
        assertThat(refresh.rotate(other.token())).isNull();
        mvc.perform(post("/api/v1/auth/refresh").with(csrf())).andExpect(status().isUnauthorized());
    }

    private Account user() { return accounts.register(email(), PASSWORD, "Synthetic user"); }
    private String email() { return UUID.randomUUID() + "@example.com"; }
    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }
    private Cookie cookie(Collection<String> headers, String name) {
        String value = headers.stream().filter(header -> header.startsWith(name + "=")).findFirst().orElseThrow();
        return new Cookie(name, value.substring(name.length() + 1, value.indexOf(';')));
    }
}
