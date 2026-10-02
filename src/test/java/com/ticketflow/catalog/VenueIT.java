package com.ticketflow.catalog;

import com.ticketflow.identity.application.*;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.DatabaseIntegrationTest;
import com.ticketflow.catalog.application.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.session.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(VenueIT.QueryCounting.class)
class VenueIT extends DatabaseIntegrationTest {
    @Autowired VenueService venues;
    @Autowired AccountService accounts;
    @Autowired AccessTokens tokens;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired QueryCounter queryCounter;

    @TestConfiguration(proxyBeanMethods = false)
    static class QueryCounting { @Bean QueryCounter queryCounter() { return new QueryCounter(); } }
    @Intercepts(@Signature(type=Executor.class, method="query", args={MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
    static class QueryCounter implements Interceptor {
        final AtomicInteger calls = new AtomicInteger();
        @Override public Object intercept(Invocation invocation) throws Throwable {
            if (((MappedStatement) invocation.getArgs()[0]).getId().startsWith("com.ticketflow.catalog.")) calls.incrementAndGet();
            return invocation.proceed();
        }
    }

    @Test
    void administratorCreatesAndQueriesVenuesWhileUsersAreDenied() throws Exception {
        String admin = adminToken();
        String body = json.writeValueAsString(Map.of("name", "Synthetic hall", "address", "Test address", "timezone", "Australia/Sydney"));
        var created = mvc.perform(post("/api/v1/admin/venues").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").isString()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").asString();
        mvc.perform(get("/api/v1/admin/venues/" + id).header("Authorization", "Bearer " + admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/venues").header("Authorization", "Bearer " + admin)).andExpect(status().isOk());
        String user = tokens.issue(accounts.register(email(), "synthetic-long-password", "User")).accessToken();
        mvc.perform(post("/api/v1/admin/venues").header("Authorization", "Bearer " + user).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/venues/" + id + "/layout").header("Authorization", "Bearer " + user)).andExpect(status().isForbidden());
    }

    @Test
    void validatesTimezoneFieldsIdentifiersAndPagination() throws Exception {
        String admin = adminToken();
        for (String zone : List.of("Mars/Olympus", "+10:00", "GMT+10")) {
            mvc.perform(post("/api/v1/admin/venues").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("name", "Hall", "address", "Address", "timezone", zone)))).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/admin/venues?size=101").header("Authorization", "Bearer " + admin)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/admin/venues/9223372036854775808").header("Authorization", "Bearer " + admin)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/admin/venues").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sectionsHaveScopedUniquenessOrderingAndReferentialIntegrity() {
        var first = venue(); var second = venue();
        var a = venues.createSection(Long.parseLong(first.id()), "Floor", 10);
        var b = venues.createSection(Long.parseLong(first.id()), "Balcony", 0);
        venues.createSection(Long.parseLong(second.id()), "Floor", 0);
        assertThat(venues.sections(Long.parseLong(first.id()))).extracting(VenueCatalog.Section::id).containsExactly(b.id(), a.id());
        assertThatThrownBy(() -> venues.createSection(Long.parseLong(first.id()), "Floor", 0)).isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).status()).isEqualTo(409);
        assertThatThrownBy(() -> venues.createSection(Long.MAX_VALUE, "Missing", 0)).isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).status()).isEqualTo(404);
    }

    @Test
    void batchSeatsPreserveGeometryAndRollBackDuplicatesOrInvalidRows() {
        var venue = venue(); var section = venues.createSection(Long.parseLong(venue.id()), "Floor", 0);
        long id = Long.parseLong(section.id());
        var seats = venues.addSeats(id, List.of(seat("2", 2, "left"), seat("1", 1, "left"), seat("3", 3, "right")));
        assertThat(seats).hasSize(3);
        queryCounter.calls.set(0);
        var layout = venues.layout(Long.parseLong(venue.id()));
        assertThat(queryCounter.calls.get()).isEqualTo(2); // One venue lookup and one ordered layout join, independent of seat count.
        assertThat(layout.sections().getFirst().seats()).extracting(VenueCatalog.PhysicalSeat::seatNumber).containsExactly("1", "2", "3");
        assertThat(layout.sections().getFirst().seats()).extracting(VenueCatalog.PhysicalSeat::blockKey).containsExactly("left", "left", "right");
        assertThatThrownBy(() -> venues.addSeats(id, List.of(seat("4", 4, "right"), seat("1", 5, "right")))).isInstanceOf(ApiException.class);
        assertThat(venues.layout(Long.parseLong(venue.id())).sections().getFirst().seats()).hasSize(3);
        assertThatThrownBy(() -> venues.addSeats(id, List.of(seat("4", 4, "right"), seat("4", 5, "right")))).isInstanceOf(ApiException.class);
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='seats'", String.class))
                .doesNotContain("status", "hold_id", "sold_order_item_id");
    }

    @Test
    void apiRejectsMixedSectionsAndInvalidCoordinatesAndPreservesEmptyLayouts() throws Exception {
        String admin = adminToken();
        var venue = venue();
        mvc.perform(get("/api/v1/admin/venues/" + venue.id() + "/layout").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sections").isEmpty());
        var section = venues.createSection(Long.parseLong(venue.id()), "Empty", 0);
        mvc.perform(get("/api/v1/admin/venues/" + venue.id() + "/layout").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sections[0].seats").isEmpty());
        Map<String, Object> seat = new HashMap<>(Map.of("rowLabel", "A", "seatNumber", "1", "positionInRow", 1, "blockKey", "left", "xCoordinate", 1, "yCoordinate", 1, "enabled", true));
        seat.put("sectionId", "another-section");
        postSeats(section.id(), admin, seat).andExpect(status().isBadRequest());
        seat.remove("sectionId"); seat.put("xCoordinate", -1);
        postSeats(section.id(), admin, seat).andExpect(status().isBadRequest());
        seat.put("xCoordinate", 0.0001);
        postSeats(section.id(), admin, seat).andExpect(status().isBadRequest());
        seat.put("xCoordinate", 1);
        postSeats(section.id(), admin, seat).andExpect(status().isCreated()).andExpect(jsonPath("$[0].id").isString());
        postSeats(Long.toString(Long.MAX_VALUE), admin, seat).andExpect(status().isNotFound());
    }

    private org.springframework.test.web.servlet.ResultActions postSeats(String section, String token, Map<String, Object> seat) throws Exception {
        return mvc.perform(post("/api/v1/admin/sections/" + section + "/seats").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("seats", List.of(seat)))));
    }
    private VenueCatalog.Venue venue() { return venues.createVenue("Synthetic " + UUID.randomUUID(), "Test address", "Australia/Sydney"); }
    private VenueService.SeatInput seat(String number, int position, String block) {
        return new VenueService.SeatInput("A", number, position, block, BigDecimal.valueOf(position), BigDecimal.ONE, true);
    }
    private String adminToken() { return tokens.issue(accounts.bootstrapAdmin(email(), "synthetic-long-password")).accessToken(); }
    private String email() { return UUID.randomUUID() + "@example.com"; }
}
