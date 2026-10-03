package com.ticketflow.identity.application;

import com.ticketflow.identity.domain.EmailAddress;
import com.ticketflow.identity.infrastructure.UserMapper;
import com.ticketflow.identity.infrastructure.UserRow;
import com.ticketflow.shared.api.ApiException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("infrastructure")
public class AccountService {
    private final UserMapper users;
    private final PasswordEncoder passwords;
    private final String dummyHash;
    public AccountService(UserMapper users, PasswordEncoder passwords) {
        this.users = users; this.passwords = passwords;
        this.dummyHash = passwords.encode(java.util.UUID.randomUUID().toString());
    }

    @Transactional
    public Account register(String email, String password, String displayName) {
        return create(email, password, displayName, "USER");
    }

    @Transactional
    public Account bootstrapAdmin(String email, String password) {
        UserRow existing = users.findByEmail(EmailAddress.normalize(email));
        if (existing != null) {
            if (!"ADMIN".equals(existing.role)) throw new IllegalStateException("Admin bootstrap identity already exists as a non-admin account");
            return account(existing);
        }
        return create(email, password, "Local administrator", "ADMIN");
    }

    private Account create(String email, String password, String displayName, String role) {
        if (password == null || password.length() < 12 || password.length() > 128) throw ApiException.invalid("Password length must be 12–128 characters");
        if (displayName == null || displayName.isBlank() || displayName.strip().length() > 80) throw ApiException.invalid("Invalid display name");
        UserRow row = new UserRow();
        row.emailNormalized = EmailAddress.normalize(email);
        row.passwordHash = passwords.encode(password);
        row.displayName = displayName.strip(); row.role = role; row.status = "ACTIVE";
        try { users.insert(row); }
        catch (DuplicateKeyException duplicate) { throw ApiException.conflict("EMAIL_EXISTS", "Email is already registered"); }
        return account(row);
    }

    public Account authenticate(String email, String password) {
        String normalized;
        try { normalized = EmailAddress.normalize(email); }
        catch (IllegalArgumentException invalid) { normalized = ""; }
        UserRow row = users.findByEmail(normalized);
        boolean matches = passwords.matches(password, row == null ? dummyHash : row.passwordHash);
        if (row == null || !matches || !"ACTIVE".equals(row.status)) throw ApiException.unauthenticated();
        return account(row);
    }

    public Account active(long id) {
        UserRow row = users.findById(id);
        if (row == null || !"ACTIVE".equals(row.status)) throw ApiException.unauthenticated();
        return account(row);
    }

    private Account account(UserRow row) {
        return new Account(row.id.toString(), row.emailNormalized, row.displayName, row.role);
    }
}
