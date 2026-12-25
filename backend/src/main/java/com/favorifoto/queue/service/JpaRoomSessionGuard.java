package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.SessionRepository;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/**
 * Real Session-backed implementation of RoomSessionGuard.
 * Blocks archiving a Room while active today Sessions exist, and blocks permanent deletion
 * whenever any historical Session row references the Room.
 */
@Component
public class JpaRoomSessionGuard implements RoomSessionGuard {
    private final SessionRepository sessions;
    private final OperatingDayRepository operatingDays;

    public JpaRoomSessionGuard(SessionRepository sessions, OperatingDayRepository operatingDays) {
        this.sessions = sessions;
        this.operatingDays = operatingDays;
    }

    @Override
    public boolean hasActiveSessionsToday(long studioId, long roomId, LocalDate today) {
        return operatingDays.findByStudioIdAndDayDate(studioId, today)
                .map(day -> sessions.existsByStudioIdAndRoomIdAndOperatingDayIdAndStatusIn(
                        studioId, roomId, day.getId(), SessionStatus.ACTIVE_STATUSES))
                .orElse(false);
    }

    @Override
    public boolean hasHistoricalSessions(long studioId, long roomId) {
        return sessions.existsByStudioIdAndRoomId(studioId, roomId);
    }
}
