package com.ticketflow.infrastructure;

import java.sql.DriverManager;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;

class MySqlMigrationIT {

    @Test
    @Timeout(180)
    void migratesAnEmptyDatabaseAndDoesNotRepeatTheMigration() throws Exception {
        try (var mysql = InfrastructureContainers.mysql()) {
            mysql.start();
            var flyway = Flyway.configure()
                    .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                    .cleanDisabled(true).load();

            int expected = flyway.info().pending().length;
            assertThat(expected).isGreaterThanOrEqualTo(2);
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(expected);
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            flyway.validate();
            try (var connection = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
                 var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT metadata_value FROM platform_metadata WHERE metadata_key = 'application'")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("ticketflow");
                assertThat(rows.next()).isFalse();
            }
        }
    }
}
