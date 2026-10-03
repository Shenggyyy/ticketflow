package com.ticketflow.order;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.*;
import com.ticketflow.order.application.*;
import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(OrderIT.ControlledTime.class)
class OrderIT extends DatabaseIntegrationTest {
    @TestConfiguration(proxyBeanMethods=false)
    static class ControlledTime { @Bean @Primary MutableClock controlledClock() { return new MutableClock(Instant.parse("2026-10-03T10:00:00Z")); } }
    @Autowired MutableClock clock;
    @Autowired CatalogService catalog; @Autowired VenueService venues; @Autowired PricingService prices; @Autowired SessionPublisher publisher;
    @Autowired HoldService holds; @Autowired OrderService orders; @Autowired HoldLifecycleService lifecycle;
    @Autowired AccountService accounts; @Autowired AccessTokens tokens; @Autowired JdbcTemplate jdbc; @Autowired MockMvc mvc;
    @BeforeEach void reset() { clock.set(Instant.parse("2026-10-03T10:00:00Z")); }
    record Fixture(long owner,long session,long hold,Instant deadline) { }
    Fixture fixture() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,4); publisher.publish(setup.sessionId());
        long owner=Long.parseLong(user().id());
        var hold=holds.create(owner,setup.sessionId(),publisher.seats(setup.sessionId()).stream().map(s->Long.parseLong(s.id())).toList(),UUID.randomUUID().toString());
        return new Fixture(owner,setup.sessionId(),Long.parseLong(hold.id()),hold.expiresAt());
    }
    Account user() { return accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User"); }
    @Test void serverSnapshotsDeadlineAndDatabaseConstraintsSurviveCatalogChanges() {
        var f=fixture();
        jdbc.update("UPDATE price_tiers SET amount_minor=9 WHERE session_id=?",f.session());
        clock.set(clock.instant().plusSeconds(15)); var order=orders.create(f.owner(),f.hold());
        assertThat(order.totalAmountMinor()).isEqualTo("49380"); assertThat(order.currency()).isEqualTo("CNY");
        assertThat(order.expiresAt()).isEqualTo(f.deadline()); assertThat(order.status()).isEqualTo("PENDING_PAYMENT");
        assertThat(order.items()).hasSize(4).extracting(OrderService.ItemView::unitAmountMinor).containsOnly("12345");
        assertThat(holds.read(f.owner(),f.hold()).status()).isEqualTo("ACTIVE");
        assertThatThrownBy(()->jdbc.update("INSERT INTO orders(user_id,hold_id,session_id,currency,total_amount_minor,expires_at,created_at) SELECT user_id,hold_id,session_id,currency,total_amount_minor,expires_at,created_at FROM orders WHERE id=?",order.id())).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE orders SET status='PAID' WHERE id=?",order.id())).isInstanceOf(org.springframework.dao.DataAccessException.class)
                .rootCause().isInstanceOf(java.sql.SQLException.class).extracting(e->((java.sql.SQLException)e).getErrorCode()).isEqualTo(3819);
        assertThatThrownBy(()->jdbc.update("UPDATE orders SET user_id=? WHERE id=?",Long.parseLong(user().id()),order.id())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void concurrentRepeatReturnsOneOrderEvenAfterCancellation() throws Exception {
        var f=fixture(); var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(4)) {
            List<Future<String>> calls=new ArrayList<>();
            for(int i=0;i<4;i++) calls.add(executor.submit(()->{ gate.await(); return orders.create(f.owner(),f.hold()).id(); }));
            gate.countDown(); Set<String> ids=new HashSet<>(); for(var call:calls) ids.add(call.get(10,TimeUnit.SECONDS)); assertThat(ids).hasSize(1);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE hold_id=?",Integer.class,f.hold())).isEqualTo(1);
        var original=orders.create(f.owner(),f.hold()); lifecycle.cancel(f.owner(),f.hold());
        var replay=orders.create(f.owner(),f.hold()); assertThat(replay.id()).isEqualTo(original.id()); assertThat(replay.status()).isEqualTo("CANCELLED");
        assertThat(replay.expiresAt()).isEqualTo(f.deadline());
    }
    @Test void invalidOwnerStateAndCurrentSeatOwnershipCannotCreateAnOrder() {
        var f=fixture(); long other=Long.parseLong(user().id());
        assertThatThrownBy(()->orders.create(other,f.hold())).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).status()).isEqualTo(404);
        clock.set(f.deadline());
        assertThatThrownBy(()->orders.create(f.owner(),f.hold())).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).code()).isEqualTo("HOLD_EXPIRED");
        lifecycle.expire(f.hold());
        assertThatThrownBy(()->orders.create(f.owner(),f.hold())).isInstanceOf(ApiException.class);
        var cancelled=fixture(); lifecycle.cancel(cancelled.owner(),cancelled.hold());
        assertThatThrownBy(()->orders.create(cancelled.owner(),cancelled.hold())).isInstanceOf(ApiException.class);
        var changed=fixture(); jdbc.update("UPDATE session_seats SET status='AVAILABLE',hold_id=NULL WHERE session_id=? LIMIT 1",changed.session());
        assertThatThrownBy(()->orders.create(changed.owner(),changed.hold())).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).code()).isEqualTo("HOLD_INVENTORY_CHANGED");
        for(var invalid:List.of(f,cancelled,changed)) assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE hold_id=?",Integer.class,invalid.hold())).isZero();
    }
    @Test void creationExpiryRaceAndConcurrentCancellationLeaveNoPayableOrphan() throws Exception {
        var f=fixture(); clock.set(f.deadline()); var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var create=executor.submit(()->{ gate.await(); try { orders.create(f.owner(),f.hold()); return "CREATED"; } catch(ApiException error) { return error.code(); } });
            var expire=executor.submit(()->{ gate.await(); lifecycle.expire(f.hold()); return true; });
            gate.countDown(); assertThat(create.get(10,TimeUnit.SECONDS)).isIn("HOLD_EXPIRED","HOLD_INACTIVE"); assertThat(expire.get(10,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE hold_id=?",Integer.class,f.hold())).isZero();
        var next=fixture(); var order=orders.create(next.owner(),next.hold()); clock.set(next.deadline());
        try(var executor=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            var cancel=executor.submit(()->{ start.await(); lifecycle.cancel(next.owner(),next.hold()); return true; });
            var expiry=executor.submit(()->{ start.await(); lifecycle.expire(next.hold()); return true; });
            start.countDown(); assertThat(cancel.get(10,TimeUnit.SECONDS)).isTrue(); assertThat(expiry.get(10,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(orders.read(next.owner(),Long.parseLong(order.id())).status()).isEqualTo("EXPIRED");
        assertThat(holds.read(next.owner(),next.hold()).status()).isEqualTo("EXPIRED");
        assertThat(publisher.seats(next.session())).extracting(s->s.status()).containsOnly("AVAILABLE");
    }
    @Test void authenticatedHttpRejectsClientMoneyAndScopesReadsAndPagination() throws Exception {
        var f=fixture(); var owner=accounts.active(f.owner()); String bearer="Bearer "+tokens.issue(owner).accessToken();
        String body="{\"holdId\":\""+f.hold()+"\"}";
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/orders").header("Authorization",bearer).contentType(MediaType.APPLICATION_JSON).content("{\"holdId\":\""+f.hold()+"\",\"totalAmountMinor\":1}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/orders").header("Authorization",bearer).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.totalAmountMinor").value("49380"));
        String id=orders.create(f.owner(),f.hold()).id(); String stranger="Bearer "+tokens.issue(user()).accessToken();
        mvc.perform(get("/api/v1/orders/"+id).header("Authorization",stranger)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/me/orders").header("Authorization",stranger)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/me/orders").header("Authorization",bearer)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get("/api/v1/me/orders?size=101").header("Authorization",bearer)).andExpect(status().isBadRequest());
    }
    @Test void realWriteFailuresRollbackBothOrderCreationAndSharedExpiration() {
        var f=fixture();
        long last=Long.parseLong(holds.read(f.owner(),f.hold()).items().getLast().sessionSeatId());
        jdbc.execute("ALTER TABLE order_items ADD CONSTRAINT ck_test_item_failure CHECK(session_seat_id<>"+last+")");
        try {
            assertThatThrownBy(()->orders.create(f.owner(),f.hold())).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE hold_id=?",Integer.class,f.hold())).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_items WHERE hold_id=?",Integer.class,f.hold())).isZero();
        } finally { jdbc.execute("ALTER TABLE order_items DROP CHECK ck_test_item_failure"); }
        var order=orders.create(f.owner(),f.hold()); clock.set(f.deadline());
        jdbc.execute("ALTER TABLE seat_holds ADD CONSTRAINT ck_test_hold_failure CHECK(user_id<>"+f.owner()+" OR status='ACTIVE')");
        try {
            assertThatThrownBy(()->lifecycle.expire(f.hold())).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(orders.read(f.owner(),Long.parseLong(order.id())).status()).isEqualTo("PENDING_PAYMENT");
            assertThat(holds.read(f.owner(),f.hold()).status()).isEqualTo("ACTIVE");
            assertThat(publisher.seats(f.session())).extracting(s->s.status()).containsOnly("HELD");
        } finally { jdbc.execute("ALTER TABLE seat_holds DROP CHECK ck_test_hold_failure"); }
        lifecycle.expire(f.hold());
        assertThat(orders.read(f.owner(),Long.parseLong(order.id())).status()).isEqualTo("EXPIRED");
    }
}
