package com.favorifoto.queue.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Blocks a client after too many failed logins (in-memory, per client address and login identifier). */
@Component
public class LoginThrottle {
    private static final int MAX_FAILURES = 5;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int EVICTION_THRESHOLD = 256;
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    public <T> T guard(String key, Supplier<T> login) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(WINDOW);
        if (failures.size() >= EVICTION_THRESHOLD) {
            evictExpiredEntries(cutoff);
        }

        boolean[] throttled = {false};
        failures.computeIfPresent(key, (k, q) -> {
            while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) q.pollFirst();
            if (q.isEmpty()) return null;
            if (q.size() >= MAX_FAILURES) throttled[0] = true;
            return q;
        });
        if (throttled[0]) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    Map.of("minutes", 15),
                    "Đăng nhập sai quá nhiều lần. Vui lòng thử lại sau 15 phút");
        }

        try {
            T result = login.get();
            failures.remove(key);
            return result;
        } catch (ApiException e) {
            if (e.getStatus() == HttpStatus.UNAUTHORIZED) {
                Instant failNow = Instant.now(clock);
                Instant failCutoff = failNow.minus(WINDOW);
                failures.compute(key, (k, q) -> {
                    Deque<Instant> next = q != null ? q : new ArrayDeque<>();
                    while (!next.isEmpty() && next.peekFirst().isBefore(failCutoff)) next.pollFirst();
                    next.addLast(failNow);
                    return next;
                });
            }
            throw e;
        }
    }

    private void evictExpiredEntries(Instant cutoff) {
        for (String k : failures.keySet()) {
            failures.computeIfPresent(k, (key, q) -> {
                while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) q.pollFirst();
                return q.isEmpty() ? null : q;
            });
        }
    }
}
