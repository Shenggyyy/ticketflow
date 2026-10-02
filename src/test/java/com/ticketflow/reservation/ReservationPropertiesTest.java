package com.ticketflow.reservation;

import com.ticketflow.reservation.application.ReservationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import static org.assertj.core.api.Assertions.*;

class ReservationPropertiesTest {
    @Configuration(proxyBeanMethods=false)
    @EnableConfigurationProperties(ReservationProperties.class)
    static class Binding { }
    private final ApplicationContextRunner context=new ApplicationContextRunner().withUserConfiguration(Binding.class);
    @Test void safeDefaultsAreBoundWithoutInfrastructure() {
        context.run(application->{
            assertThat(application.getBean(ReservationProperties.class).holdMinutes()).isEqualTo(10);
            assertThat(application.getBean(ReservationProperties.class).cleanupDelayMs()).isEqualTo(15000);
        });
    }
    @Test void rejectsUnboundedHoldsAndOutOfRangeCleanupIntervals() {
        context.withPropertyValues("ticketflow.reservation.hold-minutes=31").run(application->assertThat(application).hasFailed());
        context.withPropertyValues("ticketflow.reservation.cleanup-delay-ms=9999").run(application->assertThat(application).hasFailed());
        context.withPropertyValues("ticketflow.reservation.cleanup-delay-ms=30001").run(application->assertThat(application).hasFailed());
    }
}
