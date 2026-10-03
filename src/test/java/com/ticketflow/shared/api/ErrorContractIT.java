package com.ticketflow.shared.api;

import com.ticketflow.support.DatabaseIntegrationTest;
import com.ticketflow.identity.application.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"ticketflow.rate-limit.auth-per-minute=2", "ticketflow.rate-limit.writes-per-minute=2"})
@Import(ErrorContractIT.Probes.class)
@ExtendWith(OutputCaptureExtension.class)
class ErrorContractIT extends DatabaseIntegrationTest {
    @Autowired MockMvc mvc; @Autowired AccountService accounts; @Autowired AccessTokens tokens;
    @TestConfiguration(proxyBeanMethods=false) static class Probes { @Bean Probe probe() { return new Probe(); } }
    @RestController static class Probe {
        @GetMapping("/api/v1/admin/error/{kind}") void fail(@PathVariable String kind) {
            switch(kind) {
                case "database" -> throw new org.springframework.dao.DataAccessResourceFailureException("synthetic-private-secret");
                case "unexpected" -> throw new IllegalStateException("synthetic-private-secret");
                default -> throw ApiException.conflict("STATE_CONFLICT","State conflict");
            }
        }
        @PostMapping("/api/v1/admin/budget") void write() { }
    }
    @Test void errorsStayClassifiedWithSafeBodiesAndCorrelatedCorsDenials() throws Exception {
        String id="error-contract";
        var user=accounts.register(UUID.randomUUID()+"@synthetic.invalid","synthetic-password","User");
        var admin=accounts.bootstrapAdmin(UUID.randomUUID()+"@synthetic.invalid","synthetic-password");
        String bearer="Bearer "+tokens.issue(admin).accessToken();
        mvc.perform(get("/api/v1/me").header("X-Request-ID",id)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.requestId").value(id));
        mvc.perform(get("/api/v1/admin/venues").header("Authorization","Bearer "+tokens.issue(user).accessToken())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/events/not-an-id")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/events/9223372036854775807")).andExpect(status().isNotFound());
        for(var pair:java.util.Map.of("conflict",409,"database",503,"unexpected",500).entrySet()) {
            mvc.perform(get("/api/v1/admin/error/"+pair.getKey()).header("Authorization",bearer).header("X-Request-ID",id))
                    .andExpect(status().is(pair.getValue())).andExpect(jsonPath("$.requestId").value(id))
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("synthetic-private-secret"))))
                    .andExpect(jsonPath("$.stackTrace").doesNotExist());
        }
        mvc.perform(options("/api/v1/auth/login").header("X-Request-ID",id).header("Origin","https://denied.invalid").header("Access-Control-Request-Method","POST"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN_ORIGIN")).andExpect(jsonPath("$.requestId").value(id));
    }
    @Test void realAuthAndVerifiedAccountBudgetsReturn429WithoutBusinessEffects() throws Exception {
        for(int i=0;i<2;i++) mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType("application/json").content("{\"email\":\"missing@synthetic.invalid\",\"password\":\"wrong\"}")) .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").with(csrf()).header("X-Request-ID","limited-auth").contentType("application/json").content("{}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After")).andExpect(jsonPath("$.code").value("RATE_LIMITED")).andExpect(jsonPath("$.requestId").value("limited-auth"));
        var admin=accounts.bootstrapAdmin(UUID.randomUUID()+"@synthetic.invalid","synthetic-password");
        String bearer="Bearer "+tokens.issue(admin).accessToken();
        for(int i=0;i<2;i++) mvc.perform(post("/api/v1/admin/budget").header("Authorization",bearer)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/admin/budget").header("Authorization",bearer)).andExpect(status().isTooManyRequests());
        var other=accounts.bootstrapAdmin(UUID.randomUUID()+"@synthetic.invalid","synthetic-password");
        mvc.perform(post("/api/v1/admin/budget").header("Authorization","Bearer "+tokens.issue(other).accessToken())).andExpect(status().isOk());
    }
    @Test void structuredLogsCorrelateWithoutHeadersBodyQueryOrRawPathSecrets(CapturedOutput output) throws Exception {
        String secret="synthetic-log-secret-2026";
        var user=accounts.register(UUID.randomUUID()+"@synthetic.invalid",secret,"User");
        String token=tokens.issue(user).accessToken();
        mvc.perform(get("/api/v1/me").queryParam("password",secret).queryParam("ticketCode","synthetic-private-ticket")
                .header("Authorization","Bearer "+token).header("X-Request-ID","safe-log-id")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/events/synthetic-secret-path").header("X-Request-ID","safe-log-path")).andExpect(status().isBadRequest());
        org.assertj.core.api.Assertions.assertThat(output.getAll()).contains("\"requestId\":\"safe-log-id\"", "\"route\":\"/api/v1/me\"", "\"operation\":\"http_request\"")
                .doesNotContain(secret,token,"synthetic-private-ticket","synthetic-secret-path");
        org.assertj.core.api.Assertions.assertThat(org.slf4j.MDC.get("requestId")).isNull();
    }
}
