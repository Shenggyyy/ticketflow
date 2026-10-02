package com.ticketflow.identity.application;

import com.ticketflow.identity.infrastructure.RefreshMapper;
import com.ticketflow.identity.infrastructure.SecurityProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("infrastructure")
public class RefreshSessions {
    private final RefreshMapper sessions;
    private final AccountService accounts;
    private final SecurityProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public RefreshSessions(RefreshMapper sessions, AccountService accounts, SecurityProperties properties, Clock clock) {
        this.sessions = sessions; this.accounts = accounts; this.properties = properties; this.clock = clock;
    }

    public record Grant(Account account, String token, Instant expiresAt) {
        @Override public String toString() { return "RefreshGrant[REDACTED]"; }
    }

    @Transactional
    public Grant start(Account account) {
        Instant expires = clock.instant().plus(Duration.ofDays(properties.refreshDays())).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var family = new RefreshMapper.Family(UUID.randomUUID().toString(), Long.parseLong(account.id()), utc(expires), null);
        sessions.insertFamily(family);
        return issue(account, family);
    }

    @Transactional
    public Grant rotate(String token) {
        if (!validShape(token)) return null;
        var observed = sessions.find(hash(token));
        if (observed == null) return null;
        var family = sessions.lockFamily(observed.familyId);
        // The nonlocking lookup supplies an immutable family ID only. Reread mutable session state after the family lock.
        var current = sessions.lockSession(hash(token));
        var now = utc(clock.instant());
        if (family.revokedAt() != null) return null;
        if (current.revokedAt != null || current.replacedBy != null || !now.isBefore(family.expiresAt())
                || !now.isBefore(current.expiresAt)) {
            revoke(family.id(), now);
            return null; // Return a result: throwing here would roll back the replay revocation.
        }
        Account account;
        try { account = accounts.active(family.userId()); }
        catch (com.ticketflow.shared.api.ApiException disabled) { revoke(family.id(), now); return null; }
        var grant = issue(account, family);
        var replacement = sessions.find(hash(grant.token()));
        if (sessions.rotate(current.id, replacement.id, now) != 1) throw new IllegalStateException("Refresh rotation invariant failed");
        return grant;
    }

    @Transactional
    public void logout(String token) {
        if (!validShape(token)) return;
        var current = sessions.find(hash(token));
        if (current == null) return;
        var family = sessions.lockFamily(current.familyId);
        revoke(family.id(), utc(clock.instant()));
    }

    private Grant issue(Account account, RefreshMapper.Family family) {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var session = new RefreshMapper.Session();
        session.userId = Long.parseLong(account.id()); session.familyId = family.id();
        session.tokenHash = hash(token); session.expiresAt = family.expiresAt();
        sessions.insertSession(session);
        return new Grant(account, token, family.expiresAt().toInstant(ZoneOffset.UTC));
    }
    private void revoke(String familyId, LocalDateTime now) {
        sessions.revokeFamily(familyId, now); sessions.revokeSessions(familyId, now);
    }
    private boolean validShape(String token) { return token != null && token.matches("[A-Za-z0-9_-]{43}"); }
    private LocalDateTime utc(Instant instant) { return LocalDateTime.ofInstant(instant, ZoneOffset.UTC); }
    private String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
