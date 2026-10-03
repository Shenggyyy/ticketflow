package com.ticketflow.identity;

import com.ticketflow.identity.domain.EmailAddress;
import com.ticketflow.identity.infrastructure.UserMapper;
import com.ticketflow.identity.infrastructure.UserRow;
import com.ticketflow.support.DatabaseIntegrationTest;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.*;

class UserPersistenceIT extends DatabaseIntegrationTest {
    @Autowired UserMapper users;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate jdbc;

    @Test
    void preservesOnlyHashedCredentialsAndEnforcesConcurrentNormalizedUniqueness() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        String hash = passwords.encode("synthetic-long-password");
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var attempts = new java.util.ArrayList<Future<Boolean>>();
            for (int i = 0; i < 2; i++) attempts.add(executor.submit(() -> {
                start.await();
                UserRow row = new UserRow();
                row.emailNormalized = EmailAddress.normalize(" " + email.toUpperCase() + " ");
                row.passwordHash = hash;
                row.displayName = "Synthetic user";
                row.role = "USER";
                row.status = "ACTIVE";
                try { users.insert(row); return true; }
                catch (DuplicateKeyException expected) { return false; }
            }));
            start.countDown();
            int successes = 0;
            for (var attempt : attempts) if (attempt.get(10, TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
        }
        var saved = users.findByEmail(email);
        assertThat(saved.id).isPositive();
        assertThat(saved.passwordHash).isEqualTo(hash);
        assertThat(saved.role).isEqualTo("USER");
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users'", String.class))
                .contains("password_hash").doesNotContain("password", "raw_password");
    }
}
