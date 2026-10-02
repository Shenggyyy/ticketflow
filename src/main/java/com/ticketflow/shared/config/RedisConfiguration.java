package com.ticketflow.shared.config;

import java.time.Duration;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

@Configuration(proxyBeanMethods = false)
@Profile("infrastructure")
public class RedisConfiguration {

    @Bean
    LettuceConnectionFactory redisConnectionFactory(RedisProperties properties) {
        var server = new RedisStandaloneConfiguration(properties.host(), properties.port());
        server.setPassword(properties.password());
        var client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofMillis(properties.commandTimeoutMillis()))
                .shutdownTimeout(Duration.ofMillis(100))
                .clientOptions(ClientOptions.builder().socketOptions(SocketOptions.builder()
                        .connectTimeout(Duration.ofMillis(properties.connectTimeoutMillis())).build()).build())
                .build();
        return new LettuceConnectionFactory(server, client);
    }

    @Bean
    HealthIndicator redisHealthIndicator(RedisConnectionFactory factory) {
        return () -> {
            try (var connection = factory.getConnection()) {
                return "PONG".equals(connection.ping()) ? Health.up().build() : Health.down().build();
            } catch (RuntimeException exception) {
                // Connection errors are classified without exporting credentials or dependency messages.
                return Health.down().build();
            }
        };
    }
}
