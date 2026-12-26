package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Pure calculator for QR Link 3-hour expiry aligned to a Booking's final Session end (GMT+7).
 */
public final class QrLinkExpirationCalculator {
    public static final Duration EXPIRY_WINDOW = Duration.ofHours(3);

    private QrLinkExpirationCalculator() {}

    /**
     * Computes expiresAt = 3 hours after the Booking's final Session end:
     * - If any active Session (WAITING, ON_AIR, REMIND) exists: max(scheduledStart + durationMinutes) in GMT+7 + 3h.
     * - Else if any DONE Session exists: max(finishedAt) + 3h (falling back to scheduled end if finishedAt is null).
     * - Else (all CANCELED / NO_SHOW or empty): now + 3h.
     */
    public static Instant computeExpiresAt(OperatingDay day, List<Session> sessions, Instant now) {
        LocalDate dayDate = day != null ? day.getDayDate() : now.atZone(ClockConfig.STUDIO_ZONE).toLocalDate();
        if (sessions == null || sessions.isEmpty()) {
            return now.plus(EXPIRY_WINDOW);
        }

        Instant maxActiveEnd = null;
        for (Session s : sessions) {
            if (s.getStatus().isActive()) {
                Instant candidateEnd = scheduledEndInstant(dayDate, s);
                if (s.getStartedAt() != null) {
                    Instant startedEnd = s.getStartedAt().plus(Duration.ofMinutes(s.getDurationMinutes()));
                    if (startedEnd.isAfter(candidateEnd)) {
                        candidateEnd = startedEnd;
                    }
                }
                if (maxActiveEnd == null || candidateEnd.isAfter(maxActiveEnd)) {
                    maxActiveEnd = candidateEnd;
                }
            }
        }
        if (maxActiveEnd != null) {
            return maxActiveEnd.plus(EXPIRY_WINDOW);
        }

        Instant maxDoneEnd = null;
        for (Session s : sessions) {
            if (s.getStatus() == SessionStatus.DONE) {
                Instant end = s.getFinishedAt() != null ? s.getFinishedAt() : scheduledEndInstant(dayDate, s);
                if (maxDoneEnd == null || end.isAfter(maxDoneEnd)) {
                    maxDoneEnd = end;
                }
            }
        }
        if (maxDoneEnd != null) {
            return maxDoneEnd.plus(EXPIRY_WINDOW);
        }

        return now.plus(EXPIRY_WINDOW);
    }

    public static Instant scheduledStartInstant(LocalDate dayDate, Session s) {
        return ZonedDateTime.of(dayDate, s.getScheduledStart(), ClockConfig.STUDIO_ZONE).toInstant();
    }

    public static Instant scheduledEndInstant(LocalDate dayDate, Session s) {
        return ZonedDateTime.of(dayDate, s.getScheduledStart(), ClockConfig.STUDIO_ZONE)
                .plusMinutes(s.getDurationMinutes())
                .toInstant();
    }
}
