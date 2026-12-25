package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.AuthSession;
import com.favorifoto.queue.repo.AuthSessionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Database-backed login sessions, so they survive restarts and redeploys. The cookie carries a random
 * token; only its SHA-256 hash is stored. Expiry slides, but is only rewritten once a session is past
 * half of its lifetime so ordinary requests do not cause a write.
 */
@Service
public class SessionStore {
    public static final String MANAGER = "MANAGER";
    public static final String STAFF = "STAFF";

    public record Info(Long staffId, String name) {}

    private static final SecureRandom RANDOM = new SecureRandom();
    private final AuthSessionRepository sessions;
    private final Clock clock;

    public SessionStore(AuthSessionRepository sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    /** @return the raw token to put in the cookie */
    @Transactional
    public String create(String role, Long staffId, String name, Duration ttl) {
        Instant now = Instant.now(clock);
        sessions.deleteExpired(now); // housekeeping; keeps the table small without a scheduler
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        AuthSession s = new AuthSession();
        s.setTokenHash(hash(token));
        s.setRole(role);
        s.setStaffId(staffId);
        s.setStaffName(name);
        s.setExpiresAt(now.plus(ttl));
        sessions.save(s);
        return token;
    }

    /** Looks up a live session of the given role; renews it if it is past half its lifetime. */
    @Transactional
    public Optional<Info> find(String token, String role, Duration ttl) {
        if (token == null || token.isBlank()) return Optional.empty();
        Optional<AuthSession> found = sessions.findById(hash(token));
        if (found.isEmpty() || !found.get().getRole().equals(role)) return Optional.empty();
        AuthSession s = found.get();
        Instant now = Instant.now(clock);
        if (s.getExpiresAt().isBefore(now)) {
            sessions.delete(s);
            return Optional.empty();
        }
        if (s.getExpiresAt().isBefore(now.plus(ttl.dividedBy(2)))) s.setExpiresAt(now.plus(ttl));
        return Optional.of(new Info(s.getStaffId(), s.getStaffName()));
    }

    @Transactional
    public void delete(String token) {
        if (token != null) sessions.deleteById(hash(token));
    }

    @Transactional
    public void deleteForStaff(long staffId) {
        sessions.deleteByStaffId(staffId);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
