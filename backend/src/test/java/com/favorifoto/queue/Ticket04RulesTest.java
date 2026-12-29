package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.service.QueueSweepService;
import com.favorifoto.queue.service.RoomReservationService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

/**
 * Pure zero-DB unit tests for Ticket 04 rules:
 * - 1-hour unarrived auto-cancel anchor: max(earliest_scheduled_start, created_at) + 60m
 * - Reservation range [start, start + duration + changeover) in GMT+7
 */
class Ticket04RulesTest {

    @Test
    void autoCancelUsesScheduledStartWhenScheduledAfterCreation() {
        Instant createdAt = Instant.parse("2026-12-25T03:00:00Z"); // 10:00 GMT+7
        Instant scheduled = Instant.parse("2026-12-25T04:00:00Z"); // 11:00 GMT+7
        assertFalse(QueueSweepService.isAutoCancelDue(scheduled, createdAt, Instant.parse("2026-12-25T04:59:59Z")));
        assertTrue(QueueSweepService.isAutoCancelDue(scheduled, createdAt, Instant.parse("2026-12-25T05:00:00Z")));
    }

    @Test
    void autoCancelUsesCreatedAtWhenCreatedAfterScheduledStart() {
        Instant scheduled = Instant.parse("2026-12-25T03:00:00Z");
        Instant createdAt = Instant.parse("2026-12-25T03:15:00Z");
        assertFalse(QueueSweepService.isAutoCancelDue(scheduled, createdAt, Instant.parse("2026-12-25T04:14:59Z")));
        assertTrue(QueueSweepService.isAutoCancelDue(scheduled, createdAt, Instant.parse("2026-12-25T04:15:00Z")));
    }

    @Test
    void reservationRangeIncludesChangeoverMinutesAfterLength() {
        OperatingDay day = new OperatingDay();
        day.setDayDate(LocalDate.of(2026, 12, 25));
        var range = RoomReservationService.computeRange(day, LocalTime.of(14, 0), 15, 2);
        Instant expectedStart = ZonedDateTime.of(2026, 12, 25, 14, 0, 0, 0, ClockConfig.STUDIO_ZONE).toInstant();
        assertEquals(expectedStart, range.start());
        assertEquals(Duration.ofMinutes(17), Duration.between(range.start(), range.end()));
    }
}
