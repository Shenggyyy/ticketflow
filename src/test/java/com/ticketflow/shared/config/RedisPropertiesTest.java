package com.ticketflow.shared.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class RedisPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfiguration.class)
            .withPropertyValues("spring.profiles.active=infrastructure",
                    "ticketflow.redis.host=127.0.0.1", "ticketflow.redis.port=6379",
                    "ticketflow.redis.password=synthetic-secret",
                    "ticketflow.redis.connect-timeout-millis=1000", "ticketflow.redis.command-timeout-millis=1000");

    @Test
    void rejectsAnUnboundedCommandTimeout() {
        runner.withPropertyValues("ticketflow.redis.command-timeout-millis=6000")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsMissingCredentialsBeforeCreatingTheClient() {
        runner.withUserConfiguration(RedisConfiguration.class).withPropertyValues("ticketflow.redis.password=")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void redactsPropertyRepresentation() {
        runner.run(context -> assertThat(context.getBean(RedisProperties.class).toString())
                .doesNotContain("synthetic-secret"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RedisProperties.class)
    static class PropertiesConfiguration {
    }
}
