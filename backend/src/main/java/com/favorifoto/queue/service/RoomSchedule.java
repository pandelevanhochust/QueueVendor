package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.BookingCheckout;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.BookingCheckoutRepository;
import com.favorifoto.queue.repo.SessionRepository;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * What occupies a Room on an Operating Day: active Sessions plus slots held by Guests who are paying.
 * Callers that write must already hold the Operating Day row lock.
 */
@Component
public class RoomSchedule {
    /** Half-open [startMin, endMin) in minutes from midnight. */
    public record Interval(int startMin, int endMin) {
        boolean overlaps(int start, int end) {
            return start < endMin && startMin < end;
        }
    }

    private final SessionRepository sessions;
    private final BookingCheckoutRepository checkouts;

    public RoomSchedule(SessionRepository sessions, BookingCheckoutRepository checkouts) {
        this.sessions = sessions;
        this.checkouts = checkouts;
    }

    /** Busy intervals sorted by start. */
    public List<Interval> busy(long studioId, long dayId, long roomId, Instant now) {
        List<Interval> out = new ArrayList<>();
        for (Session s : sessions.findByStudioIdAndOperatingDayIdAndStatusIn(
                studioId, dayId, SessionStatus.ACTIVE_STATUSES)) {
            if (s.getRoomId() == roomId) out.add(interval(s.getScheduledStart(), s.getDurationMinutes()));
        }
        for (BookingCheckout c : checkouts.findHolding(studioId, dayId, now)) {
            if (c.getRoomId() == roomId) out.add(interval(c.getScheduledStart(), c.getDurationMinutes()));
        }
        out.sort(Comparator.comparingInt(Interval::startMin).thenComparingInt(Interval::endMin));
        return out;
    }

    /** True when a Guest other than {@code ignoreCheckoutToken} is paying for any part of [startMin, endMin). */
    public boolean isHeldByCheckout(long studioId, long dayId, long roomId, int startMin, int endMin, Instant now,
                                    String ignoreCheckoutToken) {
        return checkouts.findHolding(studioId, dayId, now).stream()
                .filter(c -> c.getRoomId() == roomId && !c.getToken().equals(ignoreCheckoutToken))
                .anyMatch(c -> interval(c.getScheduledStart(), c.getDurationMinutes()).overlaps(startMin, endMin));
    }

    /**
     * Start times that pack the free time tightly: each gap is filled from its beginning in steps of
     * {@code duration}, so a slot can start right after the previous block (10:07) instead of on a 5-minute grid.
     */
    public static List<Integer> freeStarts(List<Interval> busySorted, int fromMin, int closeMin, int duration) {
        List<Integer> starts = new ArrayList<>();
        int cursor = fromMin;
        for (Interval i : busySorted) {
            fill(starts, cursor, Math.min(i.startMin(), closeMin), duration);
            cursor = Math.max(cursor, i.endMin());
        }
        fill(starts, cursor, closeMin, duration);
        return starts;
    }

    private static void fill(List<Integer> starts, int from, int until, int duration) {
        for (int m = from; m + duration <= until; m += duration) starts.add(m);
    }

    private static Interval interval(LocalTime start, int minutes) {
        int from = start.getHour() * 60 + start.getMinute();
        return new Interval(from, from + minutes);
    }
}
