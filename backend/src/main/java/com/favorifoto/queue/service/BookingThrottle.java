package com.favorifoto.queue.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Caps public booking attempts per client address (in-memory). Generous because a shop's Wi-Fi shares one address. */
@Component
public class BookingThrottle {
    private static final int MAX_ATTEMPTS = 30;
    private static final Duration WINDOW = Duration.ofMinutes(10);
    private static final int EVICTION_THRESHOLD = 512;

    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public BookingThrottle(Clock clock) {
        this.clock = clock;
    }

    public void check(String clientIp) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(WINDOW);
        if (attempts.size() >= EVICTION_THRESHOLD) {
            for (String key : attempts.keySet()) {
                attempts.computeIfPresent(key, (k, q) -> q.peekLast().isBefore(cutoff) ? null : q);
            }
        }
        boolean[] blocked = {false};
        attempts.compute(clientIp, (k, q) -> {
            Deque<Instant> next = q != null ? q : new ArrayDeque<>();
            while (!next.isEmpty() && next.peekFirst().isBefore(cutoff)) next.pollFirst();
            if (next.size() >= MAX_ATTEMPTS) blocked[0] = true;
            else next.addLast(now);
            return next;
        });
        if (blocked[0]) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "BOOKING_RATE_LIMITED",
                    Map.of("minutes", WINDOW.toMinutes()),
                    "Quá nhiều lần đặt chỗ. Vui lòng thử lại sau ít phút");
        }
    }
}
