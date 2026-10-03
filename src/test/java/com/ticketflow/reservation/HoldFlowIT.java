package com.ticketflow.reservation;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.*;
import com.ticketflow.order.application.HoldLifecycleService;
import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HoldFlowIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired SessionPublisher publisher;
    @Autowired HoldService holds;
    @Autowired HoldLifecycleService lifecycle;
    @Autowired AccountService accounts;
    @Autowired AccessTokens tokens;
    @Autowired Clock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    record Fixture(long sessionId,List<Long> seats) { }
    Fixture fixture() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,4); publisher.publish(setup.sessionId());
        return new Fixture(setup.sessionId(),publisher.seats(setup.sessionId()).stream().map(seat->Long.parseLong(seat.id())).toList());
    }
    Account user() { return accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User"); }
    String key() { return UUID.randomUUID().toString(); }

    @Test void holdsWholeGroupsReplaysLogicalResultsAndRejectsKeyReuseOrPartialSets() {
        var fixture=fixture(); long owner=Long.parseLong(user().id());
        String key=key();
        var first=holds.create(owner,fixture.sessionId(),List.of(fixture.seats().get(1),fixture.seats().get(0)),key);
        var replay=holds.create(owner,fixture.sessionId(),List.of(fixture.seats().get(0),fixture.seats().get(1)),key);
        assertThat(replay.id()).isEqualTo(first.id()); assertThat(replay.expiresAt()).isEqualTo(first.expiresAt());
        assertThat(first.items()).hasSize(2).extracting(HoldService.ItemView::unitAmountMinor).containsOnly("12345");
        assertThatThrownBy(()->holds.create(owner,fixture.sessionId(),List.of(fixture.seats().get(2)),key)).isInstanceOf(ApiException.class)
                .extracting(error->((ApiException)error).code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThatThrownBy(()->holds.create(owner,fixture.sessionId(),List.of(fixture.seats().get(0),fixture.seats().get(2)),key())).isInstanceOf(ApiException.class);
        assertThat(publisher.seats(fixture.sessionId()).get(2).status()).isEqualTo("AVAILABLE");
        assertThatThrownBy(()->holds.create(owner,fixture.sessionId(),List.of(fixture.seats().get(2),Long.MAX_VALUE),key())).isInstanceOf(ApiException.class);
        assertThat(publisher.seats(fixture.sessionId()).get(2).status()).isEqualTo("AVAILABLE");
        assertThatThrownBy(()->holds.create(owner,fixture.sessionId(),List.of(fixture.seats().get(2),fixture.seats().get(2)),key())).isInstanceOf(ApiException.class);
        var foreign=fixture();
        assertThatThrownBy(()->holds.create(owner,fixture.sessionId(),List.of(foreign.seats().getFirst()),key())).isInstanceOf(ApiException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=?",Integer.class,fixture.sessionId())).isEqualTo(1);
    }

    @Test void singleSeatRaceHasOneSuccessAndOneBusinessConflict() throws Exception {
        var fixture=fixture(); long first=Long.parseLong(user().id()),second=Long.parseLong(user().id());
        var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> calls=new ArrayList<>();
            for(long owner:List.of(first,second)) calls.add(executor.submit(()->{
                gate.await();
                try { holds.create(owner,fixture.sessionId(),List.of(fixture.seats().getFirst()),key()); return 201; }
                catch(ApiException error) { return error.status(); }
            }));
            gate.countDown();
            assertThat(List.of(calls.get(0).get(10,TimeUnit.SECONDS),calls.get(1).get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=?",Integer.class,fixture.sessionId())).isEqualTo(1);
    }

    @Test void concurrentSameKeyCreatesOneHoldAndReturnsItToBothCallers() throws Exception {
        var fixture=fixture(); long owner=Long.parseLong(user().id()); String key=key(); var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            List<Future<String>> calls=new ArrayList<>();
            for(int i=0;i<2;i++) calls.add(executor.submit(()->{ gate.await(); return holds.create(owner,fixture.sessionId(),fixture.seats(),key).id(); }));
            gate.countDown();
            assertThat(calls.get(0).get(10,TimeUnit.SECONDS)).isEqualTo(calls.get(1).get(10,TimeUnit.SECONDS));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=?",Integer.class,fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_hold_items WHERE session_id=?",Integer.class,fixture.sessionId())).isEqualTo(4);
    }

    @Test void authenticatedApiChecksOwnershipInputsAndIdempotentCancellation() throws Exception {
        var fixture=fixture(); var owner=user(); var stranger=user();
        String bearer="Bearer "+tokens.issue(owner).accessToken(),other="Bearer "+tokens.issue(stranger).accessToken();
        String body=json.writeValueAsString(Map.of("sessionId",Long.toString(fixture.sessionId()),"seatIds",List.of(Long.toString(fixture.seats().getFirst()))));
        mvc.perform(post("/api/v1/holds").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/holds").header("Authorization",bearer).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        var result=mvc.perform(post("/api/v1/holds").header("Authorization",bearer).header("Idempotency-Key",key()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isString()).andReturn();
        String id=json.readTree(result.getResponse().getContentAsString()).get("id").asString();
        mvc.perform(get("/api/v1/holds/"+id).header("Authorization",other)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/holds/"+id).header("Authorization",other)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/holds/"+id).header("Authorization",bearer)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/holds/"+id).header("Authorization",bearer)).andExpect(status().isNoContent());
        assertThat(holds.read(Long.parseLong(owner.id()),Long.parseLong(id)).status()).isEqualTo("CANCELLED");
        assertThat(publisher.seats(fixture.sessionId()).getFirst().status()).isEqualTo("AVAILABLE");
    }
}
