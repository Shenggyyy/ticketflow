package com.ticketflow.catalog;

import com.ticketflow.catalog.application.*;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import static org.assertj.core.api.Assertions.*;

@Import(PublicationDeadlineIT.ControlledTime.class)
class PublicationDeadlineIT extends DatabaseIntegrationTest {
    @TestConfiguration(proxyBeanMethods=false)
    static class ControlledTime {
        @Bean @Primary MutableClock controlledClock() { return new MutableClock(Instant.parse("2026-10-02T10:00:00Z")); }
    }
    @Autowired MutableClock clock;
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired SessionPublisher publisher;

    @Test void controlledDeadlineUsesStrictEqualityAndAllowsPreSalePublication() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,2);
        clock.set(setup.window().salesEndTime());
        assertThatThrownBy(()->publisher.publish(setup.sessionId())).isInstanceOf(ApiException.class)
                .extracting(error->((ApiException)error).code()).isEqualTo("SALES_ENDED");
        assertThat(catalog.session(setup.sessionId()).status()).isEqualTo("DRAFT");
        clock.set(setup.window().salesStartTime().minusSeconds(1));
        assertThat(publisher.publish(setup.sessionId()).status()).isEqualTo("PUBLISHED");
    }
}
