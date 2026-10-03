package com.ticketflow.infrastructure;

import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ApplicationInfrastructureIT {

    @Container
    static final MySQLContainer MYSQL = InfrastructureContainers.mysql();

    @Container
    static final GenericContainer<?> REDIS = InfrastructureContainers.redis();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry properties) {
        properties.add("ticketflow.security.jwt-key", () -> com.ticketflow.support.DatabaseIntegrationTest.JWT_KEY);
        properties.add("ticketflow.ticket.credential-key", () -> com.ticketflow.support.DatabaseIntegrationTest.TICKET_KEY);
        properties.add("ticketflow.infrastructure.database.host", MYSQL::getHost);
        properties.add("ticketflow.infrastructure.database.port", () -> MYSQL.getMappedPort(3306));
        properties.add("ticketflow.infrastructure.database.name", MYSQL::getDatabaseName);
        properties.add("ticketflow.infrastructure.database.username", MYSQL::getUsername);
        properties.add("ticketflow.infrastructure.database.password", MYSQL::getPassword);
        properties.add("ticketflow.redis.host", REDIS::getHost);
        properties.add("ticketflow.redis.port", () -> REDIS.getMappedPort(6379));
        properties.add("ticketflow.redis.password", () -> InfrastructureContainers.REDIS_PASSWORD);
    }

    @Autowired
    private HikariDataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Flyway flyway;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private MockMvc mockMvc;

    @Test
    void wiresThePoolMigrationUtcSessionAndRollbackTogether() {
        assertThat(dataSource.getMaximumPoolSize()).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");
        assertThat(jdbc.queryForObject("SELECT ENGINE FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'platform_metadata'", String.class))
                .isEqualTo("InnoDB");
        assertThat(flyway.info().applied().length).isGreaterThanOrEqualTo(2);
        assertThat(flyway.info().pending()).isEmpty();
        new TransactionTemplate(transactions).execute(status -> {
            jdbc.update("INSERT INTO platform_metadata (metadata_key, metadata_value) VALUES (?, ?)",
                    "rollback_probe", "synthetic");
            status.setRollbackOnly();
            return null;
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_metadata WHERE metadata_key = 'rollback_probe'", Integer.class))
                .isZero();
    }

    @Test
    void exposesOnlyAggregateHealth() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/register")).andExpect(status().isUnauthorized());
    }
}
