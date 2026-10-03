package com.ticketflow.shared.config;

import com.ticketflow.support.*;
import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.AccountService;
import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.order.application.*;
import com.ticketflow.payment.application.PaymentGateway;
import com.ticketflow.reservation.infrastructure.*;
import com.ticketflow.order.infrastructure.OrderMapper;
import com.ticketflow.ticket.infrastructure.TicketMapper;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties="ticketflow.payment.simulator-enabled=true")
class QueryPlanIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog; @Autowired VenueService venues; @Autowired PricingService prices;
    @Autowired SessionPublisher publisher; @Autowired AccountService accounts; @Autowired HoldService holds;
    @Autowired OrderService orders; @Autowired CheckoutService checkout; @Autowired Clock clock;
    @Autowired JdbcTemplate jdbc; @Autowired SqlSessionFactory mybatis; @Autowired ObjectMapper json;
    String sql(Class<?> mapper,String method,Object parameters) { return mybatis.getConfiguration().getMappedStatement(mapper.getName()+"."+method).getBoundSql(parameters).getSql(); }
    String plan(String sql,Object... args) { return jdbc.queryForObject("EXPLAIN FORMAT=JSON "+sql,String.class,args); }
    @Test void actualMapperPlansCompareIndexesAgainstExplicitIgnoredIndexBaselines() throws Exception {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,4); publisher.publish(setup.sessionId());
        long owner=Long.parseLong(accounts.register(UUID.randomUUID()+"@synthetic.invalid","synthetic-password","Owner").id());
        long other=Long.parseLong(accounts.register(UUID.randomUUID()+"@synthetic.invalid","synthetic-password","Other").id());
        var seats=publisher.seats(setup.sessionId()).stream().map(s->Long.parseLong(s.id())).toList();
        var hold=holds.create(owner,setup.sessionId(),seats.subList(0,2),UUID.randomUUID().toString());
        var order=orders.create(owner,Long.parseLong(hold.id()));
        checkout.simulate(owner,Long.parseLong(order.id()),UUID.randomUUID().toString(),PaymentGateway.Outcome.SUCCEEDED);
        long first=jdbc.queryForObject("SELECT COALESCE(MAX(id),0)+1 FROM seat_holds",Long.class);
        var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        List<Object[]> holdRows=new ArrayList<>(),orderRows=new ArrayList<>();
        // Minimal synthetic plan rows, not a booking fixture or historical business evidence.
        for(int i=0;i<1000;i++) {
            long user=i<10?owner:other; String state=i<10?"ACTIVE":"CANCELLED";
            holdRows.add(new Object[]{first+i,user,setup.sessionId(),state,now.minusSeconds(1),now.minusSeconds(600)});
            orderRows.add(new Object[]{user,first+i,setup.sessionId(),i<10?"PENDING_PAYMENT":"CANCELLED",now.minusSeconds(1),now.minusSeconds(600+i)});
        }
        jdbc.batchUpdate("INSERT INTO seat_holds(id,user_id,session_id,status,expires_at,created_at) VALUES(?,?,?,?,?,?)",holdRows);
        jdbc.batchUpdate("INSERT INTO orders(user_id,hold_id,session_id,status,currency,total_amount_minor,expires_at,created_at) VALUES(?,?,?,?,'CNY',12345,?,?)",orderRows);
        jdbc.execute("ANALYZE TABLE seat_holds,orders,tickets");
        var plans=new LinkedHashMap<String,String>();
        String expiry=sql(HoldMapper.class,"expiryCandidates",now);
        plans.put("expiry",plan(expiry,now)); plans.put("expiryWithoutIndex",plan(expiry.replace("FROM seat_holds","FROM seat_holds IGNORE INDEX(ix_hold_expiry)"),now));
        String owned=sql(OrderMapper.class,"owned",Map.of("userId",owner,"limit",20,"offset",0));
        plans.put("ownedOrders",plan(owned,owner,20,0)); plans.put("ownedOrdersWithoutIndex",plan(owned.replace("FROM orders","FROM orders IGNORE INDEX(ix_order_owner_created)"),owner,20,0));
        plans.put("pointLock",plan(sql(InventoryMapper.class,"lockSeat",seats.getFirst()),seats.getFirst()));
        plans.put("ownedTickets",plan(sql(TicketMapper.class,"owned",Map.of("owner",owner,"limit",20,"offset",0)),owner,20,0));
        assertThat(plans.get("expiry")).matches("(?s).*\"key\"\\s*:\\s*\"ix_hold_expiry\".*");
        assertThat(plans.get("ownedOrders")).matches("(?s).*\"key\"\\s*:\\s*\"ix_order_owner_created\".*");
        assertThat(plans.get("pointLock")).matches("(?s).*\"key\"\\s*:\\s*\"PRIMARY\".*");
        assertThat(plans.get("expiryWithoutIndex")).contains("using_filesort");
        assertThat(plans.get("ownedOrdersWithoutIndex")).contains("using_filesort");
        var result=new LinkedHashMap<String,Object>();
        for(var entry:plans.entrySet()) result.put(entry.getKey(),json.readTree(entry.getValue()));
        Files.writeString(Path.of("target/query-plans.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(result));
    }
}
