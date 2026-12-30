package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.BookingCheckout;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.BookingCheckoutRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.SessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/**
 * Real Session-backed implementation of RoomSessionGuard.
 * Blocks archiving a Room while active today Sessions exist or a Guest is paying for one, and blocks permanent deletion
 * whenever any historical Session row references the Room.
 */
@Component
public class JpaRoomSessionGuard implements RoomSessionGuard {
    private final SessionRepository sessions;
    private final OperatingDayRepository operatingDays;
    private final BookingCheckoutRepository checkouts;
    private final Clock clock;

    public JpaRoomSessionGuard(SessionRepository sessions, OperatingDayRepository operatingDays,
                               BookingCheckoutRepository checkouts, Clock clock) {
        this.sessions = sessions;
        this.operatingDays = operatingDays;
        this.checkouts = checkouts;
        this.clock = clock;
    }

    @Override
    public boolean hasActiveSessionsToday(long studioId, long roomId, LocalDate today) {
        if (checkouts.existsByRoomIdAndStatusInAndExpiresAtAfter(
                roomId,
                java.util.List.of(BookingCheckout.Status.OPEN, BookingCheckout.Status.AWAITING_VERIFICATION),
                Instant.now(clock))) {
            return true;
        }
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
