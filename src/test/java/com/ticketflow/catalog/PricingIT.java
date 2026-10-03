package com.ticketflow.catalog;

import com.ticketflow.catalog.application.*;
import com.ticketflow.catalog.domain.*;
import com.ticketflow.identity.application.*;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.DatabaseIntegrationTest;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PricingIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired AccountService accounts;
    @Autowired AccessTokens tokens;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;

    record Fixture(long sessionId,long sectionId) { }
    Fixture fixture() {
        var venue=venues.createVenue("Hall","Address","UTC");
        var section=venues.createSection(Long.parseLong(venue.id()),"Floor",0);
        var event=catalog.createEvent("Concert","Test","MUSIC",null);
        var now=clock.instant();
        var session=catalog.createSession(Long.parseLong(event.id()),Long.parseLong(venue.id()),new SalesWindow(now.plusSeconds(3600),now,now.plusSeconds(1800),"UTC"));
        return new Fixture(Long.parseLong(session.id()),Long.parseLong(section.id()));
    }

    @Test void pricesHaveExactMinorUnitsAndSectionMappingsWithNoPartialDuplicateWrites() {
        var first=fixture(); var second=fixture();
        var tier=prices.create(first.sessionId(),"Standard",new Money(12345,"CNY"),List.of(first.sectionId()));
        assertThat(tier.amountMinor()).isEqualTo("12345");
        assertThat(prices.list(first.sessionId())).containsExactly(tier);
        assertThatThrownBy(()->prices.create(first.sessionId(),"Other",new Money(1,"CNY"),List.of(second.sectionId()))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->prices.create(first.sessionId(),"Duplicate",new Money(1,"CNY"),List.of(first.sectionId()))).isInstanceOf(ApiException.class);
        assertThat(prices.list(first.sessionId())).hasSize(1);
        assertThatThrownBy(()->jdbc.update("INSERT INTO section_price_mappings(session_id,section_id,price_tier_id) VALUES(?,?,?)",second.sessionId(),second.sectionId(),tier.id()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void administratorApiRejectsWrongCurrencyNegativeOverflowAndRepeatedSections() throws Exception {
        var fixture=fixture();
        String admin=tokens.issue(accounts.bootstrapAdmin(UUID.randomUUID()+"@example.com","synthetic-long-password")).accessToken();
        for(var invalid:List.of(Map.of("name","Price","amountMinor",-1,"currency","CNY","sectionIds",List.of(Long.toString(fixture.sectionId()))),
                Map.of("name","Price","amountMinor",Long.MAX_VALUE,"currency","CNY","sectionIds",List.of(Long.toString(fixture.sectionId()))),
                Map.of("name","Price","amountMinor",100,"currency","USD","sectionIds",List.of(Long.toString(fixture.sectionId()))),
                Map.of("name","Price","amountMinor",100,"currency","CNY","sectionIds",List.of(Long.toString(fixture.sectionId()),Long.toString(fixture.sectionId()))))) {
            mvc.perform(post("/api/v1/admin/sessions/"+fixture.sessionId()+"/price-tiers").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(invalid))).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/admin/sessions/"+fixture.sessionId()+"/price-tiers").header("Authorization","Bearer "+admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name","Price","amountMinor",12345,"currency","CNY","sectionIds",List.of(Long.toString(fixture.sectionId()))))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.amountMinor").value("12345"));
    }
}
