package com.ticketflow.payment;

import com.ticketflow.identity.application.*;
import com.ticketflow.support.DatabaseIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="ticketflow.payment.simulator-enabled=false")
class SimulatorDisabledIT extends DatabaseIntegrationTest {
    @Autowired AccountService accounts; @Autowired AccessTokens tokens; @Autowired MockMvc mvc;
    @Test void disabledConfigurationDoesNotExposeAnAuthenticatedConfirmationEndpoint() throws Exception {
        var user=accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User");
        mvc.perform(post("/api/v1/payments/1/confirm").header("Authorization","Bearer "+tokens.issue(user).accessToken()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isNotFound());
    }
}
