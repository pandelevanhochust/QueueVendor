package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.FixedReservation;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Room;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Database-enforced Fixed-Time Room reservations backed by PostgreSQL {@code tstzrange}
 * and {@code EXCLUDE USING gist (room_id WITH =, reserved WITH &&) WHERE (released_at IS NULL)}.
 * Live Queue Checkouts and Sessions never insert rows here.
 */
@Service
public class RoomReservationService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    public record ReservationRange(Instant start, Instant end) {}

    private final JdbcTemplate jdbc;

    public RoomReservationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Computes [start, start + durationMinutes + changeoverMinutes) in GMT+7 UTC instant bounds. */
    public static ReservationRange computeRange(
            OperatingDay day, LocalTime start, int durationMinutes, int changeoverMinutes) {
        Instant startInstant = ZonedDateTime.of(day.getDayDate(), start, ClockConfig.STUDIO_ZONE).toInstant();
        Instant endInstant = startInstant.plus(Duration.ofMinutes((long) durationMinutes + Math.max(0, changeoverMinutes)));
        return new ReservationRange(startInstant, endInstant);
    }

    public void reserveForSession(
            OperatingDay day,
            Room room,
            long sessionId,
            LocalTime start,
            int durationMinutes,
            Instant now) {
        ReservationRange range = computeRange(day, start, durationMinutes, room.getChangeoverMinutes());
        try {
            jdbc.update(
                    """
                    INSERT INTO room_reservation
                        (studio_id, operating_day_id, room_id, session_id, reserved, created_at)
                    VALUES (?, ?, ?, ?, tstzrange(?, ?, '[)'), ?)
                    """,
                    day.getStudioId(),
                    day.getId(),
                    room.getId(),
                    sessionId,
                    Timestamp.from(range.start()),
                    Timestamp.from(range.end()),
                    Timestamp.from(now));
        } catch (DataIntegrityViolationException ex) {
            throw conflictFor(room, start);
        }
    }

    public void reserveForCheckout(
            OperatingDay day,
            Room room,
            String checkoutToken,
            LocalTime start,
            int durationMinutes,
            Instant now,
            List<String> alternatives) {
        ReservationRange range = computeRange(day, start, durationMinutes, room.getChangeoverMinutes());
        try {
            jdbc.update(
                    """
                    INSERT INTO room_reservation
                        (studio_id, operating_day_id, room_id, checkout_token, reserved, created_at)
                    VALUES (?, ?, ?, ?, tstzrange(?, ?, '[)'), ?)
                    """,
                    day.getStudioId(),
                    day.getId(),
                    room.getId(),
                    checkoutToken,
                    Timestamp.from(range.start()),
                    Timestamp.from(range.end()),
                    Timestamp.from(now));
        } catch (DataIntegrityViolationException ex) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("roomName", room.getName());
            params.put("scheduledStart", HHMM.format(start));
            if (alternatives != null && !alternatives.isEmpty()) {
                params.put("alternatives", alternatives);
            }
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_CONFLICT", params,
                    "Khung giờ này vừa được giữ bởi lượt đặt khác. Vui lòng chọn giờ khác");
        }
    }

    /**
     * Atomically swaps an active Checkout's reservation to a persisted Session with zero unlocked gap.
     * Returns true if an active reservation row was promoted.
     */
    public boolean promoteCheckoutToSession(String checkoutToken, long sessionId) {
        int updated = jdbc.update(
                """
                UPDATE room_reservation
                   SET checkout_token = NULL,
                       session_id = ?
                 WHERE checkout_token = ?
                   AND released_at IS NULL
                """,
                sessionId,
                checkoutToken);
        return updated > 0;
    }

    public void replaceSessionReservation(
            OperatingDay day,
            Room targetRoom,
            long sessionId,
            LocalTime newStart,
            int durationMinutes,
            boolean skipInsertOnOverrideOverlap,
            Instant now) {
        releaseForSession(sessionId, now);
        if (!skipInsertOnOverrideOverlap) {
            reserveForSession(day, targetRoom, sessionId, newStart, durationMinutes, now);
        }
    }

    public void releaseForSession(long sessionId, Instant now) {
        jdbc.update(
                "UPDATE room_reservation SET released_at = ? WHERE session_id = ? AND released_at IS NULL",
                Timestamp.from(now),
                sessionId);
    }

    public void releaseForSessions(Collection<Long> sessionIds, Instant now) {
        if (sessionIds == null || sessionIds.isEmpty()) return;
        for (Long id : sessionIds) {
            if (id != null) releaseForSession(id, now);
        }
    }

    public void releaseForCheckout(String checkoutToken, Instant now) {
        if (checkoutToken == null || checkoutToken.isBlank()) return;
        jdbc.update(
                "UPDATE room_reservation SET released_at = ? WHERE checkout_token = ? AND released_at IS NULL",
                Timestamp.from(now),
                checkoutToken);
    }

    /** Reads unreleased Fixed-Time reservations for a Room on today's Operating Day as minute intervals. */
    public List<FixedReservation> findActiveReservations(OperatingDay day, long roomId) {
        List<FixedReservation> out = new ArrayList<>();
        jdbc.query(
                """
                SELECT lower(reserved) AS start_ts, upper(reserved) AS end_ts
                  FROM room_reservation
                 WHERE studio_id = ?
                   AND operating_day_id = ?
                   AND room_id = ?
                   AND released_at IS NULL
                 ORDER BY lower(reserved) ASC
                """,
                rs -> {
                    Timestamp startTs = rs.getTimestamp("start_ts");
                    Timestamp endTs = rs.getTimestamp("end_ts");
                    if (startTs != null && endTs != null) {
                        int sMin = RoomQueueBridge.toDayMinute(day, startTs.toInstant());
                        int eMin = RoomQueueBridge.toDayMinute(day, endTs.toInstant());
                        out.add(new FixedReservation(sMin, eMin));
                    }
                },
                day.getStudioId(),
                day.getId(),
                roomId);
        return out;
    }

    public int deleteByStudioId(long studioId) {
        return jdbc.update("DELETE FROM room_reservation WHERE studio_id = ?", studioId);
    }

    private static ApiException conflictFor(Room room, LocalTime start) {
        return new ApiException(HttpStatus.CONFLICT, "SLOT_CONFLICT",
                Map.of("roomName", room.getName(), "scheduledStart", HHMM.format(start)),
                "Khung giờ này đã có ca chụp hoặc khoảng chuyển ca khác. Vui lòng chọn giờ khác");
    }
}
