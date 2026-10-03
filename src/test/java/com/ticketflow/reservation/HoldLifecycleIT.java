package com.ticketflow.reservation;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.AccountService;
import com.ticketflow.order.application.HoldLifecycleService;
import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

@Import(HoldLifecycleIT.ControlledTime.class)
@org.springframework.boot.test.context.SpringBootTest(properties="ticketflow.payment.simulator-enabled=true")
class HoldLifecycleIT extends DatabaseIntegrationTest {
    @TestConfiguration(proxyBeanMethods=false)
    static class ControlledTime { @Bean @Primary MutableClock controlledClock() { return new MutableClock(Instant.parse("2026-10-02T10:00:00Z")); } }
    @Autowired MutableClock clock;
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired SessionPublisher publisher;
    @Autowired HoldService holds;
    @Autowired HoldLifecycleService lifecycle;
    @Autowired com.ticketflow.order.application.OrderService orders;
    @Autowired com.ticketflow.order.application.CheckoutService checkout;
    @Autowired AccountService accounts;
    @Autowired JdbcTemplate jdbc;
    @BeforeEach void resetTime() { clock.set(Instant.parse("2026-10-02T10:00:00Z")); }
    record Fixture(long sessionId,List<Long> seats) { }
    Fixture fixture() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,4); publisher.publish(setup.sessionId());
        return new Fixture(setup.sessionId(),publisher.seats(setup.sessionId()).stream().map(seat->Long.parseLong(seat.id())).toList());
    }
    long user() { return Long.parseLong(accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User").id()); }
    String key() { return UUID.randomUUID().toString(); }

    @Test void exactDeadlineConcurrentWorkersAndStaleJobsNeverReleaseANewerHold() throws Exception {
        var fixture=fixture(); long owner=user();
        var first=holds.create(owner,fixture.sessionId(),fixture.seats(),key()); long oldId=Long.parseLong(first.id());
        clock.set(first.expiresAt().minusNanos(1000)); lifecycle.expire(oldId);
        assertThat(holds.read(owner,oldId).status()).isEqualTo("ACTIVE");
        clock.set(first.expiresAt());
        try(var executor=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);
            var one=executor.submit(()->{ gate.await(); lifecycle.expire(oldId); return true; });
            var two=executor.submit(()->{ gate.await(); lifecycle.cancel(owner,oldId); return true; });
            gate.countDown(); assertThat(one.get(10,TimeUnit.SECONDS)).isTrue(); assertThat(two.get(10,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(holds.read(owner,oldId).status()).isEqualTo("EXPIRED");
        assertThat(publisher.seats(fixture.sessionId())).extracting(seat->seat.status()).containsOnly("AVAILABLE");
        var next=holds.create(owner,fixture.sessionId(),fixture.seats(),key());
        lifecycle.expire(oldId); lifecycle.cancel(owner,oldId); lifecycle.sweep();
        assertThat(holds.read(owner,Long.parseLong(next.id())).status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForList("SELECT hold_id FROM session_seats WHERE session_id=?",Long.class,fixture.sessionId())).containsOnly(Long.parseLong(next.id()));
        clock.set(next.expiresAt()); lifecycle.sweep(); lifecycle.sweep();
        assertThat(holds.read(owner,Long.parseLong(next.id())).status()).isEqualTo("EXPIRED");
        assertThat(publisher.seats(fixture.sessionId())).extracting(seat->seat.status()).containsOnly("AVAILABLE");
    }

    @Test void saleWindowIsCheckedAgainstFreshServerTimeAndReplayNeverExtendsExpiredHolds() {
        var fixture=fixture(); long owner=user(); String key=key();
        var first=holds.create(owner,fixture.sessionId(),List.of(fixture.seats().getFirst()),key);
        clock.set(first.expiresAt()); lifecycle.expire(Long.parseLong(first.id()));
        var replay=holds.create(owner,fixture.sessionId(),List.of(fixture.seats().getFirst()),key);
        assertThat(replay.id()).isEqualTo(first.id()); assertThat(replay.expiresAt()).isEqualTo(first.expiresAt()); assertThat(replay.status()).isEqualTo("EXPIRED");
        clock.set(Instant.parse("2026-10-02T11:00:00Z"));
        assertThatThrownBy(()->holds.create(owner,fixture.sessionId(),List.of(fixture.seats().getFirst()),key())).isInstanceOf(ApiException.class)
                .extracting(error->((ApiException)error).code()).isEqualTo("NOT_ON_SALE");
    }

    @Test void convertedAndSoldInventoryCannotBeCancelledOrExpired() {
        var fixture=fixture(); long owner=user();
        var hold=holds.create(owner,fixture.sessionId(),fixture.seats(),key());
        var order=orders.create(owner,Long.parseLong(hold.id()));
        checkout.simulate(owner,Long.parseLong(order.id()),key(),com.ticketflow.payment.application.PaymentGateway.Outcome.SUCCEEDED);
        assertThatThrownBy(()->lifecycle.cancel(owner,Long.parseLong(hold.id()))).isInstanceOf(ApiException.class)
                .extracting(error->((ApiException)error).code()).isEqualTo("HOLD_SETTLED");
        clock.set(hold.expiresAt()); lifecycle.expire(Long.parseLong(hold.id())); lifecycle.sweep();
        assertThat(publisher.seats(fixture.sessionId())).extracting(seat->seat.status()).containsOnly("SOLD");
    }

    @Test void eightReversedOverlappingGroupsHaveOneWinnerAndNoPartialHolds() throws Exception {
        var fixture=fixture(); List<Long> users=new ArrayList<>(); for(int i=0;i<8;i++) users.add(user());
        var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(8)) {
            List<Future<String>> calls=new ArrayList<>();
            for(int i=0;i<8;i++) {
                long owner=users.get(i); var selected=i%2==0?List.of(fixture.seats().get(1),fixture.seats().get(0)):List.of(fixture.seats().get(2),fixture.seats().get(1));
                calls.add(executor.submit(()->{
                    gate.await();
                    try { holds.create(owner,fixture.sessionId(),selected,key()); return "SUCCESS"; }
                    catch(ApiException error) { return error.status()==409?error.code():"INFRASTRUCTURE_"+error.status(); }
                }));
            }
            gate.countDown(); List<String> results=new ArrayList<>(); for(var call:calls) results.add(call.get(10,TimeUnit.SECONDS));
            assertThat(results.stream().filter("SUCCESS"::equals).count()).isEqualTo(1);
            assertThat(results.stream().filter("SEAT_UNAVAILABLE"::equals).count()).isEqualTo(7);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=?",Integer.class,fixture.sessionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_hold_items WHERE session_id=?",Integer.class,fixture.sessionId())).isEqualTo(2);
        assertThat(publisher.seats(fixture.sessionId()).stream().filter(seat->"HELD".equals(seat.status())).count()).isEqualTo(2);
    }

    @Test @Timeout(120)
    void expirationSweepProcessesAtMostOneHundredCandidatesAndReconcilesTheRemainder() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,100);
        var extra=venues.createSection(setup.venueId(),"Extra",1);
        long section=Long.parseLong(extra.id());
        venues.addSeats(section,List.of(new VenueService.SeatInput("B","1",1,"block",java.math.BigDecimal.ONE,java.math.BigDecimal.ONE,true),
                new VenueService.SeatInput("B","2",2,"block",java.math.BigDecimal.valueOf(2),java.math.BigDecimal.ONE,true)));
        prices.create(setup.sessionId(),"Extra",new com.ticketflow.catalog.domain.Money(12345,"CNY"),List.of(section));
        publisher.publish(setup.sessionId());
        long owner=user(); HoldService.HoldView last=null;
        for(var seat:publisher.seats(setup.sessionId())) last=holds.create(owner,setup.sessionId(),List.of(Long.parseLong(seat.id())),key());
        clock.set(java.util.Objects.requireNonNull(last).expiresAt()); lifecycle.sweep();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=? AND status='ACTIVE'",Integer.class,setup.sessionId())).isEqualTo(2);
        lifecycle.sweep();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=? AND status='ACTIVE'",Integer.class,setup.sessionId())).isZero();
        assertThat(publisher.seats(setup.sessionId())).extracting(seat->seat.status()).containsOnly("AVAILABLE");
    }
}
