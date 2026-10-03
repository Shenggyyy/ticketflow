package com.ticketflow.order;

import com.ticketflow.support.DatabaseIntegrationTest;
import com.ticketflow.identity.application.AccountService;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="ticketflow.payment.simulator-enabled=true")
@ExtendWith(OutputCaptureExtension.class)
class FullWorkflowIT extends DatabaseIntegrationTest {
    @Autowired MockMvc mvc; @Autowired AccountService accounts; @Autowired JdbcTemplate jdbc; @Autowired ObjectMapper json;
    @Autowired @org.springframework.beans.factory.annotation.Qualifier("redisHealthIndicator") org.springframework.boot.health.contributor.HealthIndicator redisHealth;
    static final String PASSWORD="synthetic-E2E-private-password";
    record User(String id,String bearer) { }
    record Setup(String session,List<String> seats) { }
    JsonNode body(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()); }
    JsonNode write(String path,String bearer,Object data,int expected,String key) throws Exception {
        var request=post("/api/v1"+path).header("Authorization",bearer).contentType("application/json");
        if(data!=null) request.content(json.writeValueAsString(data));
        if(key!=null) request.header("Idempotency-Key",key);
        return body(mvc.perform(request).andExpect(status().is(expected)).andReturn());
    }
    String login(String email) throws Exception {
        return "Bearer "+body(mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("email",email,"password",PASSWORD)))).andExpect(status().isOk()).andReturn()).get("accessToken").asString();
    }
    User user() throws Exception {
        String email=UUID.randomUUID()+"@synthetic.invalid";
        String id=body(mvc.perform(post("/api/v1/auth/register").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("email",email,"password",PASSWORD,"displayName","Synthetic user"))))
                .andExpect(status().isCreated()).andReturn()).get("id").asString();
        return new User(id,login(email));
    }
    Setup setup() throws Exception {
        var administrator=accounts.bootstrapAdmin(UUID.randomUUID()+"@synthetic.invalid",PASSWORD);
        String admin=login(administrator.email());
        String venue=write("/admin/venues",admin,Map.of("name","Synthetic Hall","address","Test","timezone","Asia/Shanghai"),201,null).get("id").asString();
        String section=write("/admin/venues/"+venue+"/sections",admin,Map.of("name","Stalls","displayOrder",0),201,null).get("id").asString();
        var geometry=new ArrayList<Map<String,Object>>();
        for(int i=1;i<=4;i++) geometry.add(Map.of("rowLabel","A","seatNumber",""+i,"positionInRow",i,"blockKey","main","xCoordinate",i*50,"yCoordinate",0,"enabled",true));
        write("/admin/sections/"+section+"/seats",admin,Map.of("seats",geometry),201,null);
        String event=write("/admin/events",admin,Map.of("name","Synthetic concert","description","Test only","category","MUSIC"),201,null).get("id").asString();
        Instant now=Instant.now();
        String session=write("/admin/events/"+event+"/sessions",admin,Map.of("venueId",venue,"startTime",now.plusSeconds(86400).toString(),"salesStartTime",now.minusSeconds(60).toString(),"salesEndTime",now.plusSeconds(3600).toString(),"timezone","Asia/Shanghai"),201,null).get("id").asString();
        write("/admin/sessions/"+session+"/price-tiers",admin,Map.of("name","Standard","amountMinor",12800,"currency","CNY","sectionIds",List.of(section)),201,null);
        write("/admin/sessions/"+session+"/publish",admin,null,200,null);
        var response=body(mvc.perform(get("/api/v1/sessions/"+session+"/seats")).andExpect(status().isOk()).andReturn());
        var seats=new ArrayList<String>(); for(var seat:response) seats.add(seat.get("id").asString());
        return new Setup(session,seats);
    }
    @Test void completeHttpWorkflowPreservesOwnerMoneySnapshotsAndUniqueConcurrentSettlement(CapturedOutput output) throws Exception {
        var setup=setup(); var owner=user(); var other=user(); String key=UUID.randomUUID().toString();
        var request=Map.of("sessionId",setup.session(),"seatIds",setup.seats().subList(0,2));
        String hold=write("/holds",owner.bearer(),request,201,key).get("id").asString();
        assertThat(write("/holds",owner.bearer(),request,201,key).get("id").asString()).isEqualTo(hold);
        String order=write("/orders",owner.bearer(),Map.of("holdId",hold),201,null).get("id").asString();
        assertThat(write("/orders",owner.bearer(),Map.of("holdId",hold),201,null).get("id").asString()).isEqualTo(order);
        write("/payments/"+order+"/fail",owner.bearer(),null,200,UUID.randomUUID().toString());
        var gate=new CountDownLatch(1); var results=new ArrayList<Future<String>>();
        try(var executor=Executors.newFixedThreadPool(4)) {
            for(int i=0;i<4;i++) results.add(executor.submit(()->{ gate.await(); return write("/payments/"+order+"/confirm",owner.bearer(),null,200,UUID.randomUUID().toString()).get("id").asString(); }));
            gate.countDown(); var attempts=new HashSet<String>(); for(var result:results) attempts.add(result.get(10,TimeUnit.SECONDS)); assertThat(attempts).hasSize(1);
        }
        mvc.perform(get("/api/v1/orders/"+order).header("Authorization",owner.bearer())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.totalAmountMinor").value("25600"));
        mvc.perform(get("/api/v1/orders/"+order).header("Authorization",other.bearer())).andExpect(status().isNotFound());
        var tickets=body(mvc.perform(get("/api/v1/me/tickets").header("Authorization",owner.bearer())).andExpect(status().isOk()).andReturn());
        assertThat(tickets.size()).isEqualTo(2);
        for(var ticket:tickets) {
            String id=ticket.get("id").asString();
            String code=body(mvc.perform(get("/api/v1/tickets/"+id).header("Authorization",owner.bearer())).andExpect(status().isOk()).andReturn()).get("ticketCode").asString();
            assertThat(code).hasSize(43); assertThat(output.getAll()).doesNotContain(code,owner.bearer().substring(7),PASSWORD);
            mvc.perform(get("/api/v1/tickets/"+id+"/qr").header("Authorization",other.bearer())).andExpect(status().isNotFound());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=? AND status='SOLD'",Integer.class,setup.session())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM successful_payments WHERE order_id=?",Integer.class,order)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE order_id=?",Integer.class,order)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=? AND owner_user_id=?",Integer.class,order,owner.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT SUM(unit_amount_minor) FROM order_items WHERE order_id=?",Long.class,order)).isEqualTo(25600);
        assertThat(jdbc.queryForObject("SELECT status FROM seat_holds WHERE id=?",String.class,hold)).isEqualTo("CONVERTED");
    }
    @Test @org.junit.jupiter.api.Timeout(60) void redisPauseOutageStillAllowsMysqlBookingAndOnePayCancelTerminalOutcome() throws Exception {
        var setup=setup(); var owner=user(); var rival=user();
        String container=REDIS.getContainerId();
        // Freeze this fixture's Redis process while retaining its assigned endpoint.
        REDIS.getDockerClient().pauseContainerCmd(container).exec();
        try {
            assertThat(redisHealth.health().getStatus()).isEqualTo(org.springframework.boot.health.contributor.Status.DOWN);
            mvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.components").doesNotExist());
            String hold=write("/holds",owner.bearer(),Map.of("sessionId",setup.session(),"seatIds",setup.seats().subList(0,2)),201,UUID.randomUUID().toString()).get("id").asString();
            write("/holds",rival.bearer(),Map.of("sessionId",setup.session(),"seatIds",setup.seats().subList(1,3)),409,UUID.randomUUID().toString());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE user_id=?",Integer.class,rival.id())).isZero();
            String order=write("/orders",owner.bearer(),Map.of("holdId",hold),201,null).get("id").asString();
            var gate=new CountDownLatch(1);
            try(var executor=Executors.newFixedThreadPool(2)) {
                var payment=executor.submit(()->{ gate.await(); return mvc.perform(post("/api/v1/payments/"+order+"/confirm").header("Authorization",owner.bearer()).header("Idempotency-Key",UUID.randomUUID().toString())).andReturn().getResponse().getStatus(); });
                var cancellation=executor.submit(()->{ gate.await(); return mvc.perform(delete("/api/v1/holds/"+hold).header("Authorization",owner.bearer())).andReturn().getResponse().getStatus(); });
                gate.countDown(); int paid=payment.get(10,TimeUnit.SECONDS),cancelled=cancellation.get(10,TimeUnit.SECONDS);
                if(paid==200) {
                    assertThat(cancelled).isEqualTo(409);
                    assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("PAID");
                    assertThat(jdbc.queryForObject("SELECT status FROM seat_holds WHERE id=?",String.class,hold)).isEqualTo("CONVERTED");
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=? AND status='SOLD'",Integer.class,setup.session())).isEqualTo(2);
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,order)).isEqualTo(2);
                } else {
                    assertThat(paid).isEqualTo(409); assertThat(cancelled).isEqualTo(204);
                    assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("CANCELLED");
                    assertThat(jdbc.queryForObject("SELECT status FROM seat_holds WHERE id=?",String.class,hold)).isEqualTo("CANCELLED");
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=? AND status='AVAILABLE'",Integer.class,setup.session())).isEqualTo(4);
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tickets WHERE order_id=?",Integer.class,order)).isZero();
                }
            }
        } finally {
            REDIS.getDockerClient().unpauseContainerCmd(container).exec();
            org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(8),()->{
                while(!redisHealth.health().getStatus().equals(org.springframework.boot.health.contributor.Status.UP)) Thread.sleep(100);
            });
        }
    }
}
