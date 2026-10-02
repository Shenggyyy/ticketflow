package com.ticketflow.catalog;

import com.ticketflow.catalog.application.*;
import com.ticketflow.catalog.domain.SalesWindow;
import com.ticketflow.identity.application.*;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.shared.config.DatabaseClock;
import com.ticketflow.support.DatabaseIntegrationTest;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CatalogDefinitionIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired AccountService accounts;
    @Autowired AccessTokens tokens;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;
    @Autowired JdbcTemplate jdbc;

    @Test
    void draftEventsAndSessionsStayPrivateAndAdminCreationIsValidated() throws Exception {
        String admin = tokens.issue(accounts.bootstrapAdmin(UUID.randomUUID()+"@example.com","synthetic-long-password")).accessToken();
        var result = mvc.perform(post("/api/v1/admin/events").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Synthetic concert\",\"description\":\"Test\",\"category\":\"MUSIC\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andReturn();
        String id = json.readTree(result.getResponse().getContentAsString()).get("id").asString();
        mvc.perform(get("/api/v1/events/"+id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/events/"+id+"/sessions")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/events?size=101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/events")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/api/v1/admin/events").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Test\",\"description\":\"\",\"category\":\"MUSIC\",\"posterUrl\":\"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void storesUtcInstantsExactlyAndUsesDatabaseTimeIndependentlyOfHostTimezone() {
        var event = catalog.createEvent("Synthetic", "Test", "MUSIC", null);
        var venue = venues.createVenue("Hall", "Address", "Australia/Sydney");
        Instant start = OffsetDateTime.parse("2026-10-04T03:00:00.123456+11:00").toInstant();
        var session = catalog.createSession(Long.parseLong(event.id()),Long.parseLong(venue.id()),new SalesWindow(start,start.minusSeconds(120),start.minusSeconds(60),"Australia/Sydney"));
        assertThat(catalog.session(Long.parseLong(session.id())).startTime()).isEqualTo(start);
        assertThat(session.localStartTime()).endsWith("03:00:00.123456+11:00");
        assertThat(session.status()).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT start_time FROM event_sessions WHERE id=?",LocalDateTime.class,session.id())).isEqualTo(LocalDateTime.ofInstant(start,ZoneOffset.UTC));
        assertThat(clock).isInstanceOf(DatabaseClock.class);
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
        assertThat(Duration.between(jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)",LocalDateTime.class).toInstant(ZoneOffset.UTC),clock.instant()).abs()).isLessThan(Duration.ofSeconds(1));
    }

    @Test
    void rejectsMissingReferencesAndInvalidOrOffsetlessWindows() throws Exception {
        var event = catalog.createEvent("Synthetic", "Test", "MUSIC", null);
        var venue = venues.createVenue("Hall", "Address", "UTC");
        var now = clock.instant(); var window = new SalesWindow(now.plusSeconds(3600),now,now.plusSeconds(1800),"UTC");
        assertThatThrownBy(() -> catalog.createSession(Long.MAX_VALUE,Long.parseLong(venue.id()),window)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> catalog.createSession(Long.parseLong(event.id()),Long.MAX_VALUE,window)).isInstanceOf(ApiException.class);
        String admin = tokens.issue(accounts.bootstrapAdmin(UUID.randomUUID()+"@example.com","synthetic-long-password")).accessToken();
        mvc.perform(post("/api/v1/admin/events/"+event.id()+"/sessions").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("venueId",venue.id(),"startTime","2026-10-04T03:00:00","salesStartTime",now.toString(),"salesEndTime",now.plusSeconds(30).toString(),"timezone","UTC"))))
                .andExpect(status().isBadRequest());
    }
}
