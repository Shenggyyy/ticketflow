package com.ticketflow.shared.config;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class InfrastructurePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withPropertyValues("spring.profiles.active=infrastructure",
                    "ticketflow.infrastructure.database.host=127.0.0.1",
                    "ticketflow.infrastructure.database.port=3306",
                    "ticketflow.infrastructure.database.name=ticketflow",
                    "ticketflow.infrastructure.database.username=test-user",
                    "ticketflow.infrastructure.database.password=synthetic-secret-for-test",
                    "ticketflow.infrastructure.database.maximum-pool-size=10")
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void validatesBeforeOpeningADatabaseConnection() {
        runner.withUserConfiguration(PersistenceConfiguration.class)
                .withPropertyValues("ticketflow.infrastructure.database.password=")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void startupFailureAndPropertyRepresentationDoNotExposeCredentials(CapturedOutput output) {
        runner.withPropertyValues("ticketflow.infrastructure.database.port=0").run(context -> {
            assertThat(context).hasFailed();
            var trace = new StringWriter();
            context.getStartupFailure().printStackTrace(new PrintWriter(trace));
            assertThat(trace.toString()).doesNotContain("synthetic-secret-for-test");
        });
        assertThat(output.getAll()).doesNotContain("synthetic-secret-for-test");
        runner.run(context -> assertThat(context.getBean(InfrastructureProperties.class).toString())
                .doesNotContain("synthetic-secret-for-test", "test-user"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(InfrastructureProperties.class)
    static class PropertiesConfiguration {
    }
}
