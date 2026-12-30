package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.AccountRole;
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
 * Database-backed unified login sessions, surviving restarts and redeploys.
 * The single HttpOnly cookie carries a random token; only its SHA-256 hash is stored.
 * Expiry slides once a session is past half its lifetime so ordinary requests avoid unnecessary writes.
 */
@Service
public class SessionStore {
    public record SessionInfo(long accountId, Long studioId, AccountRole role) {}

    private static final SecureRandom RANDOM = new SecureRandom();
    private final AuthSessionRepository sessions;
    private final Clock clock;

    public SessionStore(AuthSessionRepository sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    /** @return raw token for the HttpOnly session cookie */
    @Transactional
    public String create(long accountId, Long studioId, AccountRole role, Duration ttl) {
        Instant now = Instant.now(clock);
        sessions.deleteExpired(now);
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        AuthSession s = new AuthSession();
        s.setTokenHash(hash(token));
        s.setAccountId(accountId);
        s.setStudioId(studioId);
        s.setRole(role);
        s.setExpiresAt(now.plus(ttl));
        sessions.save(s);
        return token;
    }

    /** Looks up a live session and slides its expiry once past half its lifetime. */
    @Transactional
    public Optional<SessionInfo> find(String token, Duration ttl) {
        if (token == null || token.isBlank()) return Optional.empty();
        Optional<AuthSession> found = sessions.findById(hash(token));
        if (found.isEmpty()) return Optional.empty();
        AuthSession s = found.get();
        Instant now = Instant.now(clock);
        if (!s.getExpiresAt().isAfter(now)) {
            sessions.delete(s);
            return Optional.empty();
        }
        if (s.getExpiresAt().isBefore(now.plus(ttl.dividedBy(2)))) {
            s.setExpiresAt(now.plus(ttl));
        }
        return Optional.of(new SessionInfo(s.getAccountId(), s.getStudioId(), s.getRole()));
    }

    @Transactional
    public void delete(String token) {
        if (token != null && !token.isBlank()) {
            sessions.deleteById(hash(token));
        }
    }

    @Transactional
    public void deleteForAccount(long accountId) {
        sessions.deleteByAccountId(accountId);
    }

    @Transactional
    public void deleteForStudio(long studioId) {
        sessions.deleteByStudioId(studioId);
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
