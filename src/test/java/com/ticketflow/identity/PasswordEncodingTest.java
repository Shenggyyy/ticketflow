package com.ticketflow.identity;

import com.ticketflow.identity.infrastructure.PasswordConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.*;

class PasswordEncodingTest {
    @Test
    void saltsHashesAndMatchesPasswordsThroughTheSupportedEncoder() {
        new ApplicationContextRunner().withUserConfiguration(PasswordConfiguration.class).run(context -> {
            var encoder = context.getBean(PasswordEncoder.class);
            String first = encoder.encode("synthetic-long-password");
            String second = encoder.encode("synthetic-long-password");
            assertThat(first).isNotEqualTo(second).doesNotContain("synthetic-long-password");
            assertThat(encoder.matches("synthetic-long-password", first)).isTrue();
            assertThat(encoder.matches("incorrect-password", first)).isFalse();
        });
    }
}
