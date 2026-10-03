package com.ticketflow.payment;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.*;
import com.ticketflow.order.application.*;
import com.ticketflow.payment.application.*;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(SettlementIT.ControlledTime.class)
@org.springframework.boot.test.context.SpringBootTest(properties="ticketflow.payment.simulator-enabled=true")
class SettlementIT extends DatabaseIntegrationTest {
    @TestConfiguration(proxyBeanMethods=false)
    static class ControlledTime { @Bean @Primary MutableClock controlledClock() { return new MutableClock(Instant.parse("2026-10-03T10:00:00Z")); } }
    @Autowired MutableClock clock; @Autowired CatalogService catalog; @Autowired VenueService venues; @Autowired PricingService prices;
    @Autowired SessionPublisher publisher; @Autowired HoldService holds; @Autowired OrderService orders; @Autowired CheckoutService checkout;
    @Autowired HoldLifecycleService lifecycle; @Autowired AccountService accounts; @Autowired AccessTokens tokens; @Autowired JdbcTemplate jdbc; @Autowired MockMvc mvc;
    @BeforeEach void reset() { clock.set(Instant.parse("2026-10-03T10:00:00Z")); }
    record Fixture(long owner,long session,long hold,long order,Instant deadline,List<Long> seats) { }
    String key() { return UUID.randomUUID().toString(); }
    Fixture fixture() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,2); publisher.publish(setup.sessionId());
        long owner=Long.parseLong(accounts.register(key()+"@example.com","synthetic-long-password","User").id());
        var seats=publisher.seats(setup.sessionId()).stream().map(s->Long.parseLong(s.id())).toList();
        var hold=holds.create(owner,setup.sessionId(),seats,key()); var order=orders.create(owner,Long.parseLong(hold.id()));
        return new Fixture(owner,setup.sessionId(),Long.parseLong(hold.id()),Long.parseLong(order.id()),hold.expiresAt(),seats);
    }
    PaymentAttempts.Attempt confirm(Fixture f,String key) { return checkout.simulate(f.owner(),f.order(),key,PaymentGateway.Outcome.SUCCEEDED); }
    void assertPaid(Fixture f) {
        assertThat(orders.read(f.owner(),f.order()).status()).isEqualTo("PAID"); assertThat(holds.read(f.owner(),f.hold()).status()).isEqualTo("CONVERTED");
        assertThat(publisher.seats(f.session())).extracting(s->s.status()).containsOnly("SOLD");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,f.order())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM successful_payments WHERE order_id=?",Integer.class,f.order())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats s JOIN order_items i ON i.id=s.sold_order_item_id AND i.session_seat_id=s.id WHERE i.order_id=?",Integer.class,f.order())).isEqualTo(2);
    }
    @Test void failureCanRetryAndReplayNeverChangesItsOriginalResultOrDeadline() {
        var f=fixture(); String failKey=key(); var failed=checkout.simulate(f.owner(),f.order(),failKey,PaymentGateway.Outcome.FAILED);
        assertThat(failed.status()).isEqualTo("FAILED"); assertThat(failed.amountMinor()).isEqualTo("24690"); assertThat(failed.provider()).isEqualTo("SIMULATOR");
        assertThat(orders.read(f.owner(),f.order()).status()).isEqualTo("PENDING_PAYMENT"); assertThat(holds.read(f.owner(),f.hold()).status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,f.order())).isZero();
        String successKey=key(); var paid=confirm(f,successKey); assertPaid(f);
        assertThat(confirm(f,successKey).id()).isEqualTo(paid.id()); assertThat(confirm(f,key()).id()).isEqualTo(paid.id());
        assertThat(checkout.simulate(f.owner(),f.order(),failKey,PaymentGateway.Outcome.FAILED).id()).isEqualTo(failed.id());
        assertThatThrownBy(()->confirm(f,failKey)).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE order_id=?",Integer.class,f.order())).isEqualTo(2);
        assertThat(orders.read(f.owner(),f.order()).expiresAt()).isEqualTo(f.deadline());
        assertThatThrownBy(()->lifecycle.cancel(f.owner(),f.hold())).isInstanceOf(ApiException.class); clock.set(f.deadline()); lifecycle.expire(f.hold()); assertPaid(f);
    }
    @Test void differentAndIdenticalConcurrentKeysBothHaveOneSettlement() throws Exception {
        for(boolean sameKey:List.of(false,true)) {
            var f=fixture(); var gate=new CountDownLatch(1); String shared=key();
            try(var executor=Executors.newFixedThreadPool(4)) {
                List<Future<String>> calls=new ArrayList<>();
                for(int i=0;i<4;i++) { String requestKey=sameKey?shared:key(); calls.add(executor.submit(()->{ gate.await(); return confirm(f,requestKey).id(); })); }
                gate.countDown(); Set<String> ids=new HashSet<>(); for(var call:calls) ids.add(call.get(10,TimeUnit.SECONDS)); assertThat(ids).hasSize(1);
            }
            assertPaid(f); assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE order_id=?",Integer.class,f.order())).isEqualTo(1);
        }
    }
    @Test void exactDeadlineAndCancelledOrdersRejectWithoutPaymentEffects() {
        var late=fixture(); clock.set(late.deadline());
        assertThatThrownBy(()->confirm(late,key())).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).code()).isEqualTo("ORDER_EXPIRED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE order_id=?",Integer.class,late.order())).isZero();
        var cancelled=fixture(); lifecycle.cancel(cancelled.owner(),cancelled.hold());
        assertThatThrownBy(()->confirm(cancelled,key())).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).code()).isEqualTo("ORDER_INACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,cancelled.order())).isZero();
        var before=fixture(); clock.set(before.deadline().minusNanos(1000)); confirm(before,key()); clock.set(before.deadline()); lifecycle.expire(before.hold()); assertPaid(before);
    }
    @Test void paymentVersusCancellationHasOnlyOneConsistentTerminalResult() throws Exception {
        for(int iteration=0;iteration<4;iteration++) {
            var f=fixture(); var gate=new CountDownLatch(1);
            try(var executor=Executors.newFixedThreadPool(2)) {
                var payment=executor.submit(()->{ gate.await(); try { return confirm(f,key()).status(); } catch(ApiException error) { return error.code(); } });
                var cancel=executor.submit(()->{ gate.await(); try { lifecycle.cancel(f.owner(),f.hold()); return "CANCELLED"; } catch(ApiException error) { return error.code(); } });
                gate.countDown(); String paid=payment.get(10,TimeUnit.SECONDS),cancelled=cancel.get(10,TimeUnit.SECONDS);
                if("SUCCEEDED".equals(paid)) { assertThat(cancelled).isEqualTo("HOLD_SETTLED"); assertPaid(f); }
                else {
                    assertThat(paid).isEqualTo("ORDER_INACTIVE"); assertThat(cancelled).isEqualTo("CANCELLED");
                    assertThat(orders.read(f.owner(),f.order()).status()).isEqualTo("CANCELLED");
                    assertThat(holds.read(f.owner(),f.hold()).status()).isEqualTo("CANCELLED");
                    assertThat(publisher.seats(f.session())).extracting(s->s.status()).containsOnly("AVAILABLE");
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,f.order())).isZero();
                }
            }
        }
    }
    @Test void paymentExpiryRaceUsesTheDeadlineAfterWaitingForLifecycleLocks() throws Exception {
        var waiting=fixture();
        try(var connection=MYSQL.createConnection("")) {
            connection.setAutoCommit(false);
            try(var statement=connection.prepareStatement("SELECT id FROM seat_holds WHERE id=? FOR UPDATE")) { statement.setLong(1,waiting.hold()); statement.executeQuery().close(); }
            var started=new CountDownLatch(1);
            try(var executor=Executors.newSingleThreadExecutor()) {
                var payment=executor.submit(()->{ started.countDown(); try { confirm(waiting,key()); return "SUCCEEDED"; } catch(ApiException error) { return error.code(); } });
                assertThat(started.await(2,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->payment.get(150,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                clock.set(waiting.deadline()); connection.commit();
                assertThat(payment.get(10,TimeUnit.SECONDS)).isEqualTo("ORDER_EXPIRED");
            }
        }
        lifecycle.expire(waiting.hold()); assertThat(orders.read(waiting.owner(),waiting.order()).status()).isEqualTo("EXPIRED");
        var f=fixture(); clock.set(f.deadline()); var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var payment=executor.submit(()->{ gate.await(); try { confirm(f,key()); return "SUCCEEDED"; } catch(ApiException error) { return error.code(); } });
            var expire=executor.submit(()->{ gate.await(); lifecycle.expire(f.hold()); return true; });
            gate.countDown(); assertThat(payment.get(10,TimeUnit.SECONDS)).isIn("ORDER_EXPIRED","ORDER_INACTIVE"); assertThat(expire.get(10,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(orders.read(f.owner(),f.order()).status()).isEqualTo("EXPIRED");
        assertThat(publisher.seats(f.session())).extracting(s->s.status()).containsOnly("AVAILABLE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,f.order())).isZero();
    }
    @Test @Timeout(120) void failuresAtEverySettlementWriteBoundaryRollbackTheWholeTransaction() {
        for(String table:List.of("payment_attempts","session_seats","seat_holds","orders","successful_payments","tickets")) {
            var f=fixture(); String predicate=switch(table) {
                case "session_seats" -> "session_id<>"+f.session()+" OR status<>'SOLD'";
                case "seat_holds" -> "user_id<>"+f.owner()+" OR status<>'CONVERTED'";
                case "orders" -> "hold_id<>"+f.hold()+" OR status<>'PAID'";
                case "payment_attempts" -> "order_id<>"+f.order()+" OR status<>'SUCCEEDED'";
                case "successful_payments" -> "order_id<>"+f.order();
                default -> "session_seat_id<>"+f.seats().getLast();
            };
            jdbc.execute("ALTER TABLE "+table+" ADD CONSTRAINT ck_test_settlement_failure CHECK("+predicate+")");
            String requestKey=key();
            try {
                assertThatThrownBy(()->confirm(f,requestKey)).isInstanceOf(org.springframework.dao.DataAccessException.class);
                assertThat(orders.read(f.owner(),f.order()).status()).isEqualTo("PENDING_PAYMENT"); assertThat(holds.read(f.owner(),f.hold()).status()).isEqualTo("ACTIVE");
                assertThat(publisher.seats(f.session())).extracting(s->s.status()).containsOnly("HELD");
                for(String effect:List.of("payment_attempts","successful_payments","tickets")) assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+effect+" WHERE order_id=?",Integer.class,f.order())).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE user_id=? AND scope='payment:simulate'",Integer.class,f.owner())).isZero();
            } finally { jdbc.execute("ALTER TABLE "+table+" DROP CHECK ck_test_settlement_failure"); }
            confirm(f,requestKey); assertPaid(f);
        }
    }
    @Test void httpRequiresOwnerAuthenticationKeyAndRejectsClientMoney() throws Exception {
        var f=fixture(); String route="/api/v1/payments/"+f.order()+"/confirm";
        String bearer="Bearer "+tokens.issue(accounts.active(f.owner())).accessToken();
        long other=Long.parseLong(accounts.register(key()+"@example.com","synthetic-long-password","Other").id());
        mvc.perform(post(route)).andExpect(status().isUnauthorized());
        mvc.perform(post(route).header("Authorization",bearer)).andExpect(status().isBadRequest());
        mvc.perform(post(route).header("Authorization","Bearer "+tokens.issue(accounts.active(other)).accessToken()).header("Idempotency-Key",key())).andExpect(status().isNotFound());
        mvc.perform(post(route).header("Authorization",bearer).header("Idempotency-Key",key()).contentType(MediaType.APPLICATION_JSON).content("{\"amountMinor\":1}")).andExpect(status().isBadRequest());
        mvc.perform(post(route).header("Authorization",bearer).header("Idempotency-Key",key())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED")).andExpect(jsonPath("$.amountMinor").value("24690"));
        assertPaid(f);
    }
}
