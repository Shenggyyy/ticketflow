package com.ticketflow.infrastructure;

import java.time.Duration;
import java.util.UUID;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;

public final class InfrastructureContainers {

    public static final String REDIS_PASSWORD = UUID.randomUUID().toString();

    private InfrastructureContainers() {
    }

    public static MySQLContainer mysql() {
        return new MySQLContainer(requiredImage("mysql"))
                .withDatabaseName("ticketflow_test")
                .withUsername("ticketflow_test")
                .withPassword(UUID.randomUUID().toString())
                .withStartupTimeout(Duration.ofMinutes(2));
    }

    public static GenericContainer<?> redis() {
        return new GenericContainer<>(requiredImage("redis"))
                .withExposedPorts(6379).withEnv("REDIS_PASSWORD", REDIS_PASSWORD)
                .withCommand("sh", "-c", "exec redis-server --requirepass \"$REDIS_PASSWORD\"")
                .withStartupTimeout(Duration.ofMinutes(1));
    }

    private static String requiredImage(String dependency) {
        var image = System.getProperty("ticketflow.test." + dependency + "-image");
        if (image == null || image.isBlank()) {
            throw new IllegalStateException("Run integration tests with the Maven integration profile.");
        }
        return image;
    }
}
