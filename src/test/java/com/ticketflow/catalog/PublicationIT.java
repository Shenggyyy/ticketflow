package com.ticketflow.catalog;

import com.ticketflow.catalog.application.*;
import com.ticketflow.catalog.domain.Money;
import com.ticketflow.reservation.application.InventoryService;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PublicationIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired SessionPublisher publisher;
    @Autowired Clock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoSpyBean InventoryService inventory;

    @Test void publishesCompletePublicInventoryAndFreezesLayoutAndPrices() throws Exception {
        var setup=fixture();
        mvc.perform(get("/api/v1/sessions/"+setup.sessionId()+"/seats")).andExpect(status().isNotFound());
        assertThat(publisher.publish(setup.sessionId()).status()).isEqualTo("PUBLISHED");
        assertThat(publisher.publish(setup.sessionId()).status()).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=?",Integer.class,setup.sessionId())).isEqualTo(4);
        mvc.perform(get("/api/v1/events/"+setup.eventId())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/events/"+setup.eventId()+"/sessions")).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("PUBLISHED"));
        mvc.perform(get("/api/v1/sessions/"+setup.sessionId()+"/seats")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").isString()).andExpect(jsonPath("$[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$[0].amountMinor").value("12345")).andExpect(jsonPath("$[0].holdId").doesNotExist())
                .andExpect(jsonPath("$[0].userId").doesNotExist());
        assertThatThrownBy(()->venues.createSection(setup.venueId(),"Late",1)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->venues.addSeats(setup.sectionId(),List.of(new VenueService.SeatInput("B","1",1,"block",BigDecimal.ONE,BigDecimal.ONE,true)))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->prices.create(setup.sessionId(),"Late",new Money(1,"CNY"),List.of(setup.sectionId()))).isInstanceOf(ApiException.class);
    }

    @Test void incompleteMappingsFailWithoutAnyPartialPublicationOrFreeze() {
        var setup=fixture();
        var missing=venues.createSection(setup.venueId(),"Unpriced",1);
        venues.addSeats(Long.parseLong(missing.id()),List.of(new VenueService.SeatInput("A","1",1,"block",BigDecimal.ONE,BigDecimal.ONE,true)));
        assertThatThrownBy(()->publisher.publish(setup.sessionId())).isInstanceOf(ApiException.class);
        assertUnpublished(setup);
    }

    @Test void failureAfterRealInventoryWritesRollsBackAllModulesTogether() {
        var setup=fixture();
        InventoryService target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(inventory);
        doAnswer(invocation->{ invocation.callRealMethod(); throw new IllegalStateException("Synthetic post-inventory failure"); }).when(target).define(any());
        assertThatThrownBy(()->publisher.publish(setup.sessionId())).isInstanceOf(IllegalStateException.class);
        assertUnpublished(setup);
    }

    @Test void concurrentPublicationProducesOneCompleteInventory() throws Exception {
        var setup=fixture(); var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            List<Future<String>> calls=new ArrayList<>();
            for(int i=0;i<2;i++) calls.add(executor.submit(()->{ gate.await(); return publisher.publish(setup.sessionId()).status(); }));
            gate.countDown();
            for(var call:calls) assertThat(call.get(10,TimeUnit.SECONDS)).isEqualTo("PUBLISHED");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=?",Integer.class,setup.sessionId())).isEqualTo(4);
    }

    private CatalogFixture.Setup fixture() { return CatalogFixture.create(catalog,venues,prices,clock,4); }
    private void assertUnpublished(CatalogFixture.Setup setup) {
        assertThat(catalog.session(setup.sessionId()).status()).isEqualTo("DRAFT");
        assertThat(catalog.event(setup.eventId(),true).status()).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_sales WHERE session_id=?",Integer.class,setup.sessionId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=?",Integer.class,setup.sessionId())).isZero();
        assertThat(jdbc.queryForObject("SELECT layout_frozen FROM venues WHERE id=?",Boolean.class,setup.venueId())).isFalse();
    }
}
