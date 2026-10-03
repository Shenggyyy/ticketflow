package com.ticketflow.support;

import com.ticketflow.infrastructure.InfrastructureContainers;
import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public abstract class DatabaseIntegrationTest {
    @Container public static final MySQLContainer MYSQL = InfrastructureContainers.mysql();
    @Container public static final GenericContainer<?> REDIS = InfrastructureContainers.redis();
    public static final String JWT_KEY = randomKey();
    public static final String TICKET_KEY = randomKey();

    private static String randomKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry properties) {
        properties.add("ticketflow.infrastructure.database.host", MYSQL::getHost);
        properties.add("ticketflow.infrastructure.database.port", () -> MYSQL.getMappedPort(3306));
        properties.add("ticketflow.infrastructure.database.name", MYSQL::getDatabaseName);
        properties.add("ticketflow.infrastructure.database.username", MYSQL::getUsername);
        properties.add("ticketflow.infrastructure.database.password", MYSQL::getPassword);
        properties.add("ticketflow.redis.host", REDIS::getHost);
        properties.add("ticketflow.redis.port", () -> REDIS.getMappedPort(6379));
        properties.add("ticketflow.redis.password", () -> InfrastructureContainers.REDIS_PASSWORD);
        properties.add("ticketflow.security.jwt-key", () -> JWT_KEY);
        properties.add("ticketflow.ticket.credential-key", () -> TICKET_KEY);
    }
}
