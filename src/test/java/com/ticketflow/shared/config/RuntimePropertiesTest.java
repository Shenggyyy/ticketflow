package com.ticketflow.shared.config;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class RuntimePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void environmentOverridesTheYamlDefault() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("test-environment",
                                Map.of("TICKETFLOW_INSTANCE_NAME", "node-a", "SHUTDOWN_GRACE_SECONDS", "20"))))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(RuntimeProperties.class).instanceName()).isEqualTo("node-a");
                    assertThat(context.getBean(RuntimeProperties.class).shutdownGraceSeconds()).isEqualTo(20);
                });
    }

    @Test
    void invalidShutdownBudgetFailsAtStartup() {
        runner.withPropertyValues("ticketflow.runtime.shutdown-grace-seconds=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void missingRequiredNameFailsAtStartup() {
        new ApplicationContextRunner().withUserConfiguration(PropertiesConfiguration.class)
                .withPropertyValues("ticketflow.runtime.shutdown-grace-seconds=10")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RuntimeProperties.class)
    static class PropertiesConfiguration {
    }
}
