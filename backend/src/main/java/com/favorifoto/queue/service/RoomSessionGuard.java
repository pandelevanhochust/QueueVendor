package com.favorifoto.queue.service;

import java.time.LocalDate;

/**
 * Seam for checking whether a Room has active today Sessions or any historical Sessions.
 * Ticket 03 supplies a default no-op implementation (returning false) until Ticket 04 wires
 * the normalized `session` table queries.
 */
public interface RoomSessionGuard {
    boolean hasActiveSessionsToday(long studioId, long roomId, LocalDate today);

    boolean hasHistoricalSessions(long studioId, long roomId);
}
