package com.ticketflow.ticket;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.*;
import com.ticketflow.order.application.*;
import com.ticketflow.payment.application.PaymentGateway;
import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.shared.idempotency.Idempotency;
import com.ticketflow.shared.transaction.RetryingTransactions;
import com.ticketflow.ticket.application.*;
import com.ticketflow.support.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="ticketflow.payment.simulator-enabled=true")
class TicketIT extends DatabaseIntegrationTest {
    @Autowired Clock clock; @Autowired CatalogService catalog; @Autowired VenueService venues; @Autowired PricingService prices; @Autowired SessionPublisher publisher;
    @Autowired AccountService accounts; @Autowired AccessTokens tokens; @Autowired HoldService holds; @Autowired OrderService orders; @Autowired CheckoutService checkout;
    @Autowired TicketService tickets; @Autowired RetryingTransactions transactions; @Autowired JdbcTemplate jdbc; @Autowired MockMvc mvc;
    record Fixture(long owner,long order,long hold,CatalogFixture.Setup setup,List<TicketIssuance.Item> items) { }
    String key() { return UUID.randomUUID().toString(); }
    Fixture fixture(boolean pay) {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,2); publisher.publish(setup.sessionId());
        long owner=Long.parseLong(accounts.register(key()+"@example.com","synthetic-long-password","User").id());
        var hold=holds.create(owner,setup.sessionId(),publisher.seats(setup.sessionId()).stream().map(s->Long.parseLong(s.id())).toList(),key());
        var order=orders.create(owner,Long.parseLong(hold.id()));
        var items=order.items().stream().map(i->new TicketIssuance.Item(Long.parseLong(i.id()),Long.parseLong(i.sessionSeatId()),setup.sessionId(),i.sectionName(),i.rowLabel(),i.seatNumber(),Long.parseLong(i.unitAmountMinor()),i.currency())).toList();
        if(pay) checkout.simulate(owner,Long.parseLong(order.id()),key(),PaymentGateway.Outcome.SUCCEEDED);
        return new Fixture(owner,Long.parseLong(order.id()),Long.parseLong(hold.id()),setup,items);
    }
    @Test void ownedSnapshotsSurviveCatalogChangesAndCredentialsAreOnlyHashedAndEncryptedAtRest() {
        var f=fixture(true); var before=tickets.list(f.owner(),0,20); assertThat(before).hasSize(2);
        jdbc.update("UPDATE events SET name='Changed display' WHERE id=?",f.setup().eventId());
        jdbc.update("UPDATE venues SET name='Changed venue' WHERE id=?",f.setup().venueId());
        jdbc.update("UPDATE price_tiers SET amount_minor=1 WHERE id=?",f.setup().priceTierId());
        var view=tickets.read(f.owner(),Long.parseLong(before.getFirst().id()));
        assertThat(view.ticket().eventName()).isEqualTo("Synthetic concert"); assertThat(view.ticket().venueName()).isEqualTo("Synthetic hall");
        assertThat(view.ticket().unitAmountMinor()).isEqualTo("12345"); assertThat(view.ticket().startTime()).isEqualTo(f.setup().window().startTime());
        assertThat(view.ticketCode()).matches("[A-Za-z0-9_-]{43}");
        var stored=jdbc.queryForMap("SELECT ticket_code_hash,credential_ciphertext FROM tickets WHERE id=?",view.ticket().id());
        assertThat(stored.get("ticket_code_hash")).isEqualTo(Idempotency.hash(view.ticketCode())); assertThat(stored.get("credential_ciphertext").toString()).startsWith("v1.").doesNotContain(view.ticketCode());
        assertThat(view.toString()).doesNotContain(view.ticketCode());
        var other=tickets.read(f.owner(),Long.parseLong(before.getLast().id())); assertThat(other.ticketCode()).isNotEqualTo(view.ticketCode());
    }
    @Test void concurrentIssuanceIsIdempotentAndUniquenessRejectsCompetingEntitlements() throws Exception {
        var f=fixture(true); var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(4)) {
            List<Future<Boolean>> calls=new ArrayList<>();
            for(int i=0;i<4;i++) calls.add(executor.submit(()->{ gate.await(); transactions.execute(()->{ tickets.issue(f.order(),f.owner(),f.items(),clock.instant()); return null; }); return true; }));
            gate.countDown(); for(var call:calls) assertThat(call.get(10,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(tickets.list(f.owner(),0,20)).hasSize(2);
        assertThatThrownBy(()->jdbc.update("INSERT INTO tickets(order_id,order_item_id,session_seat_id,owner_user_id,issued_at) SELECT order_id,order_item_id,session_seat_id,owner_user_id,issued_at FROM tickets WHERE order_id=? LIMIT 1",f.order())).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        long stranger=Long.parseLong(accounts.register(key()+"@example.com","synthetic-long-password","Other").id());
        assertThatThrownBy(()->jdbc.update("UPDATE tickets SET owner_user_id=? WHERE order_id=?",stranger,f.order())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void snapshotOrCredentialFailurePropagatesToTheWholeSettlement() {
        for(String table:List.of("ticket_snapshots","tickets")) {
            var f=fixture(false); String predicate=table.equals("ticket_snapshots")?"session_id<>"+f.setup().sessionId():"owner_user_id<>"+f.owner()+" OR ticket_code_hash IS NULL";
            jdbc.execute("ALTER TABLE "+table+" ADD CONSTRAINT ck_test_ticket_failure CHECK("+predicate+")");
            String requestKey=key();
            try {
                assertThatThrownBy(()->checkout.simulate(f.owner(),f.order(),requestKey,PaymentGateway.Outcome.SUCCEEDED)).isInstanceOf(org.springframework.dao.DataAccessException.class);
                assertThat(orders.read(f.owner(),f.order()).status()).isEqualTo("PENDING_PAYMENT"); assertThat(holds.read(f.owner(),f.hold()).status()).isEqualTo("ACTIVE");
                assertThat(publisher.seats(f.setup().sessionId())).extracting(s->s.status()).containsOnly("HELD"); assertThat(tickets.list(f.owner(),0,20)).isEmpty();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE order_id=?",Integer.class,f.order())).isZero();
            } finally { jdbc.execute("ALTER TABLE "+table+" DROP CHECK ck_test_ticket_failure"); }
            checkout.simulate(f.owner(),f.order(),requestKey,PaymentGateway.Outcome.SUCCEEDED); assertThat(tickets.list(f.owner(),0,20)).hasSize(2);
        }
    }
    @Test void httpListsHideCredentialsAndDetailsAndQrRequireTheOwner() throws Exception {
        var f=fixture(true); String id=tickets.list(f.owner(),0,20).getFirst().id();
        String owner="Bearer "+tokens.issue(accounts.active(f.owner())).accessToken();
        var stranger=accounts.register(key()+"@example.com","synthetic-long-password","Other"); String other="Bearer "+tokens.issue(stranger).accessToken();
        mvc.perform(get("/api/v1/me/tickets").header("Authorization",owner)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").isString()).andExpect(jsonPath("$[0].ticketCode").doesNotExist()).andExpect(jsonPath("$[0].credentialCiphertext").doesNotExist());
        mvc.perform(get("/api/v1/tickets/"+id)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/tickets/"+id).header("Authorization",other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/tickets/"+id+"/qr").header("Authorization",other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/tickets/"+id).header("Authorization",owner)).andExpect(status().isOk()).andExpect(jsonPath("$.ticketCode").isString()).andExpect(header().string("Cache-Control","no-store"));
        var png=mvc.perform(get("/api/v1/tickets/"+id+"/qr").header("Authorization",owner)).andExpect(status().isOk()).andExpect(content().contentType("image/png")).andReturn().getResponse().getContentAsByteArray();
        assertThat(png).hasSizeGreaterThan(100);
        mvc.perform(get("/api/v1/me/tickets?size=101").header("Authorization",owner)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE tickets SET status='VOIDED' WHERE id=?",id);
        assertThatThrownBy(()->tickets.read(f.owner(),Long.parseLong(id))).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).code()).isEqualTo("TICKET_INACTIVE");
    }
}
