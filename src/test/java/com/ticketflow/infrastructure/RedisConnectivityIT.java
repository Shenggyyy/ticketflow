package com.ticketflow.infrastructure;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.testcontainers.containers.GenericContainer;

import com.ticketflow.shared.config.RedisConfiguration;
import com.ticketflow.shared.config.RedisProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

@Timeout(120)
class RedisConnectivityIT {

    @Test
    void authenticatesAndReportsABoundedRedactedFailureWhenRedisStops() {
        try (var redis = InfrastructureContainers.redis()) {
            redis.start();
            runner(redis).run(context -> {
                assertThat(context).hasNotFailed();
                var indicator = context.getBean("redisHealthIndicator", HealthIndicator.class);
                assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
                redis.stop();
                var failed = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                    return indicator.health();
                });
                assertThat(failed.getStatus()).isEqualTo(Status.DOWN);
                assertThat(failed.getDetails()).isEmpty();
            });
        }
    }

    @Test
    void rejectsIncorrectCredentialsWithoutExportingTheError() {
        try (var redis = InfrastructureContainers.redis()) {
            redis.start();
            runner(redis).withPropertyValues("ticketflow.redis.password=incorrect-synthetic-password")
                    .run(context -> {
                        var indicator = context.getBean("redisHealthIndicator", HealthIndicator.class);
                        var failed = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                            return indicator.health();
                        });
                        assertThat(failed.getStatus()).isEqualTo(Status.DOWN);
                        assertThat(failed.getDetails()).isEmpty();
                    });
        }
    }

    private ApplicationContextRunner runner(GenericContainer<?> redis) {
        return new ApplicationContextRunner()
                .withUserConfiguration(PropertiesConfiguration.class, RedisConfiguration.class)
                .withPropertyValues("spring.profiles.active=infrastructure",
                        "ticketflow.redis.host=" + redis.getHost(),
                        "ticketflow.redis.port=" + redis.getMappedPort(6379),
                        "ticketflow.redis.password=" + InfrastructureContainers.REDIS_PASSWORD,
                        "ticketflow.redis.connect-timeout-millis=300",
                        "ticketflow.redis.command-timeout-millis=300");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RedisProperties.class)
    static class PropertiesConfiguration {
    }
}
