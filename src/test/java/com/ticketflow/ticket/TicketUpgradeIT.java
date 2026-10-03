package com.ticketflow.ticket;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.AccountService;
import com.ticketflow.order.application.*;
import com.ticketflow.payment.application.PaymentGateway;
import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.ticket.application.*;
import com.ticketflow.support.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=12","ticketflow.payment.simulator-enabled=true"})
@Import(TicketUpgradeIT.LegacySettlement.class)
class TicketUpgradeIT extends DatabaseIntegrationTest {
    @TestConfiguration(proxyBeanMethods=false)
    static class LegacySettlement {
        @Bean @Primary TicketIssuance legacyIssuance(JdbcTemplate jdbc) {
            return (order,owner,items,now)->{
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                for(var item:items) jdbc.update("INSERT INTO tickets(order_id,order_item_id,session_seat_id,owner_user_id,issued_at) VALUES(?,?,?,?,?)",order,item.orderItemId(),item.sessionSeatId(),owner,LocalDateTime.ofInstant(now,ZoneOffset.UTC));
            };
        }
    }
    @Autowired Clock clock; @Autowired CatalogService catalog; @Autowired VenueService venues; @Autowired PricingService prices; @Autowired SessionPublisher publisher;
    @Autowired AccountService accounts; @Autowired HoldService holds; @Autowired OrderService orders; @Autowired CheckoutService checkout;
    @Autowired TicketService tickets; @Autowired JdbcTemplate jdbc; @Autowired DataSource dataSource;
    @Test void upgradingAnAlreadyPaidM6DatabasePreservesEntitlementsAndInitializesLegacyCredentialsOnce() throws Exception {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,2); publisher.publish(setup.sessionId());
        long owner=Long.parseLong(accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User").id());
        var hold=holds.create(owner,setup.sessionId(),publisher.seats(setup.sessionId()).stream().map(s->Long.parseLong(s.id())).toList(),UUID.randomUUID().toString());
        var order=orders.create(owner,Long.parseLong(hold.id())); checkout.simulate(owner,Long.parseLong(order.id()),UUID.randomUUID().toString(),PaymentGateway.Outcome.SUCCEEDED);
        var ids=jdbc.queryForList("SELECT id FROM tickets WHERE order_id=? ORDER BY id",Long.class,order.id()); assertThat(ids).hasSize(2);
        var migration=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate(); assertThat(migration.migrationsExecuted).isEqualTo(1);
        assertThat(orders.read(owner,Long.parseLong(order.id())).status()).isEqualTo("PAID");
        assertThat(jdbc.queryForList("SELECT id FROM tickets WHERE order_id=? ORDER BY id",Long.class,order.id())).isEqualTo(ids);
        assertThat(tickets.list(owner,0,20)).hasSize(2).extracting(TicketService.TicketView::eventName).containsOnly("Synthetic concert");
        assertThat(jdbc.queryForObject("SELECT ticket_code_hash FROM tickets WHERE id=?",String.class,ids.getFirst())).isNull();
        String code;
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate=new java.util.concurrent.CountDownLatch(1);
            var first=executor.submit(()->{ gate.await(); return tickets.read(owner,ids.getFirst()).ticketCode(); });
            var second=executor.submit(()->{ gate.await(); return tickets.read(owner,ids.getFirst()).ticketCode(); });
            gate.countDown(); code=first.get(10,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(second.get(10,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(code);
        }
        assertThat(tickets.read(owner,ids.getFirst()).ticketCode()).isEqualTo(code);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,order.id())).isEqualTo(2);
        assertThat(Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate().migrationsExecuted).isZero();
    }
}
