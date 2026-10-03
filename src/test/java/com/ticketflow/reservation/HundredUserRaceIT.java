package com.ticketflow.reservation;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.*;
import com.ticketflow.support.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Correctness experiment: 100 distinct authenticated actors, not a capacity benchmark. */
@Import(HundredUserRaceIT.ControlledTime.class)
class HundredUserRaceIT extends DatabaseIntegrationTest {
    @TestConfiguration(proxyBeanMethods=false)
    static class ControlledTime {
        @Bean @Primary MutableClock clock() { return new MutableClock(Instant.parse("2026-10-03T10:00:00Z")); }
    }
    @Autowired MutableClock clock;
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired SessionPublisher publisher;
    @Autowired AccountService accounts;
    @Autowired AccessTokens tokens;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    record Outcome(int status, String code) { }

    @Test @Timeout(180)
    void hundredAuthenticatedUsersHaveOneWinnerNinetyNineConflictsAndNoOverselling() throws Exception {
        var fixture = CatalogFixture.create(catalog, venues, prices, clock, 1);
        publisher.publish(fixture.sessionId());
        String seat = publisher.seats(fixture.sessionId()).getFirst().id();
        List<String> bearers = new ArrayList<>();
        // Pre-authentication excludes password hashing/login limits from the reservation experiment.
        for (int i = 0; i < 100; i++) {
            var account = accounts.register(UUID.randomUUID()+"@synthetic.invalid", "Synthetic-race-password-2026!", "Synthetic actor");
            bearers.add("Bearer " + tokens.issue(account).accessToken());
        }
        String body = json.writeValueAsString(Map.of("sessionId", Long.toString(fixture.sessionId()), "seatIds", List.of(seat)));
        var ready = new CountDownLatch(100);
        var start = new CountDownLatch(1);
        Map<String, Long> categories = new TreeMap<>();
        try (var executor = Executors.newFixedThreadPool(100)) {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (String bearer : bearers) futures.add(executor.submit(() -> {
                ready.countDown();
                if (!start.await(20, TimeUnit.SECONDS)) throw new TimeoutException("Race start barrier timed out");
                var response = mvc.perform(post("/api/v1/holds").header("Authorization", bearer)
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json").content(body))
                        .andReturn().getResponse();
                int status = response.getStatus();
                return new Outcome(status, status == 201 ? "SUCCESS" : json.readTree(response.getContentAsString()).path("code").asString());
            }));
            try { assertThat(ready.await(20, TimeUnit.SECONDS)).as("All 100 actors reached the start barrier").isTrue(); }
            finally { start.countDown(); }
            for (var future : futures) {
                try {
                    var result = future.get(30, TimeUnit.SECONDS);
                    String category = result.status == 201 ? "success" : result.status == 409 && "SEAT_UNAVAILABLE".equals(result.code)
                            ? "inventory_conflict" : result.status == 429 ? "rate_limited" : result.status >= 500 ? "system_error" : "other_error";
                    categories.merge(category, 1L, Long::sum);
                } catch (TimeoutException timeout) { categories.merge("timeout", 1L, Long::sum); }
            }
        }
        System.out.println("100-user HTTP-filter/MySQL correctness experiment: " + categories);
        assertThat(categories).containsExactlyInAnyOrderEntriesOf(Map.of("success", 1L, "inventory_conflict", 99L));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=?", Integer.class, fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_hold_items WHERE session_id=?", Integer.class, fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=? AND status='HELD' AND hold_id IS NOT NULL", Integer.class, fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=? AND status='SOLD'", Integer.class, fixture.sessionId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets t JOIN session_seats s ON s.id=t.session_seat_id WHERE s.session_id=?", Integer.class, fixture.sessionId())).isZero();
    }
}
