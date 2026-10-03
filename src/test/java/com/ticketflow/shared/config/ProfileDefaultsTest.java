package com.ticketflow.shared.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.*;

class ProfileDefaultsTest {
    @Test void localHttpAndTestSchedulingDefaultsSurviveProfileGroupExpansion() {
        new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer()).withPropertyValues("spring.profiles.active=local").run(context->{
            assertThat(context.getEnvironment().getProperty("ticketflow.security.secure-cookies",Boolean.class)).isFalse();
            assertThat(context.getEnvironment().getProperty("ticketflow.security.allowed-origins[0]")).isEqualTo("http://localhost:5173");
        });
        new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer()).withPropertyValues("spring.profiles.active=test").run(context->{
            assertThat(context.getEnvironment().getProperty("ticketflow.reservation.cleanup-enabled",Boolean.class)).isFalse();
        });
        new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer()).withPropertyValues("spring.profiles.active=local,production").run(context->{
            assertThat(context.getEnvironment().getProperty("ticketflow.security.secure-cookies",Boolean.class)).isTrue();
        });
    }
}
