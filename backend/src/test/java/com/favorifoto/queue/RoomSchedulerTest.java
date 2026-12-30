package com.favorifoto.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.favorifoto.queue.domain.scheduler.RoomScheduler;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.CallDecision;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.CallDecisionKind;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.DurationStats;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.FixedReservation;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.OccupiedState;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.QueuedSession;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.RoomState;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.ScheduledStart;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.TimelineResult;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.WaitRange;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pure zero-DB unit tests for the R1/R4/R6/R7 Room Scheduler & Wait Estimate engine.
 */
class RoomSchedulerTest {

    private static int hm(int h, int m) {
        return h * 60 + m;
    }

    private static QueuedSession live(long id, long bookingId, int ticket, int queuePos, int duration, boolean arrived) {
        return new QueuedSession(id, bookingId, ticket, false, null, queuePos, duration, arrived);
    }

    private static QueuedSession fixed(long id, long bookingId, int ticket, int startMin, int duration, boolean arrived) {
        return new QueuedSession(id, bookingId, ticket, true, startMin, null, duration, arrived);
    }

    // ---- Scheduler Test Cases A–E from BOOKING_FEATUREPLAN_PLAN.md -----------------------------------

    @Test
    void caseA_windowUsedAllowsLiveSessionBeforeFixedWithinArrivalWindow() {
        // Room free 15:10; live #5, #6, #7 (10m each); F at 15:30 (10m); changeover 2m; window 5m
        RoomState state = new RoomState(
                hm(15, 10), hm(21, 0), 2, 5, 2,
                OccupiedState.free(),
                List.of(
                        live(5, 5, 5, 1, 10, true),
                        live(6, 6, 6, 2, 10, true),
                        live(7, 7, 7, 3, 10, true),
                        fixed(99, 99, 99, hm(15, 30), 10, true)),
                Set.of());

        TimelineResult result = RoomScheduler.simulate(state, DurationStats.PLANNED_ONLY);
        assertEquals(
                List.of(
                        new ScheduledStart(5, hm(15, 10)),
                        new ScheduledStart(6, hm(15, 22)),
                        new ScheduledStart(99, hm(15, 34)),
                        new ScheduledStart(7, hm(15, 46))),
                result.starts());
    }

    @Test
    void caseB_zeroMinuteWindowHoldsRoomForFixedAtExactPromisedStart() {
        // Same as A with 0-minute Arrival Window
        RoomState state = new RoomState(
                hm(15, 10), hm(21, 0), 2, 0, 2,
                OccupiedState.free(),
                List.of(
                        live(5, 5, 5, 1, 10, true),
                        live(6, 6, 6, 2, 10, true),
                        live(7, 7, 7, 3, 10, true),
                        fixed(99, 99, 99, hm(15, 30), 10, true)),
                Set.of());

        TimelineResult result = RoomScheduler.simulate(state, DurationStats.PLANNED_ONLY);
        assertEquals(
                List.of(
                        new ScheduledStart(5, hm(15, 10)),
                        new ScheduledStart(99, hm(15, 30)),
                        new ScheduledStart(6, hm(15, 42)),
                        new ScheduledStart(7, hm(15, 54))),
                result.starts());
    }

    @Test
    void caseC_shorterLiveSessionFitsBeforeFixedWhenEarlierLiveDoesNot() {
        // Room free 15:22; #6 is 20 min, #7 is 7 min; F at 15:30 (10m); changeover 2m; window 5m
        RoomState state = new RoomState(
                hm(15, 22), hm(21, 0), 2, 5, 2,
                OccupiedState.free(),
                List.of(
                        live(6, 6, 6, 1, 20, true),
                        live(7, 7, 7, 2, 7, true),
                        fixed(99, 99, 99, hm(15, 30), 10, true)),
                Set.of());

        TimelineResult result = RoomScheduler.simulate(state, DurationStats.PLANNED_ONLY);
        assertEquals(
                List.of(
                        new ScheduledStart(7, hm(15, 22)),
                        new ScheduledStart(99, hm(15, 31)),
                        new ScheduledStart(6, hm(15, 43))),
                result.starts());
    }

    @Test
    void caseD_nobodyElseWaitingHoldsUntilFixedStart() {
        RoomState state = new RoomState(
                hm(15, 10), hm(21, 0), 2, 5, 2,
                OccupiedState.free(),
                List.of(fixed(99, 99, 99, hm(15, 30), 10, true)),
                Set.of());

        TimelineResult result = RoomScheduler.simulate(state, DurationStats.PLANNED_ONLY);
        assertEquals(List.of(new ScheduledStart(99, hm(15, 30))), result.starts());

        CallDecision decision = RoomScheduler.chooseNext(state, DurationStats.PLANNED_ONLY);
        assertEquals(CallDecisionKind.HOLD_FOR_FIXED, decision.kind());
        assertEquals(99L, decision.sessionId());
    }

    @Test
    void caseE_fixedIsDueCallsFixedFirstThenLive() {
        RoomState state = new RoomState(
                hm(15, 34), hm(21, 0), 2, 5, 2,
                OccupiedState.free(),
                List.of(
                        live(7, 7, 7, 1, 10, true),
                        fixed(99, 99, 99, hm(15, 30), 10, true)),
                Set.of());

        TimelineResult result = RoomScheduler.simulate(state, DurationStats.PLANNED_ONLY);
        assertEquals(
                List.of(
                        new ScheduledStart(99, hm(15, 34)),
                        new ScheduledStart(7, hm(15, 46))),
                result.starts());

        CallDecision decision = RoomScheduler.chooseNext(state, DurationStats.PLANNED_ONLY);
        assertEquals(CallDecisionKind.CALL, decision.kind());
        assertEquals(99L, decision.sessionId());
    }

    // ---- R4 Edge Cases: Arrival Window, Unarrived & Cross-Room Skip ---------------------------------

    @Test
    void chooseNextHoldsWhileFixedArrivalWindowOpenThenFlagsWindowClosed() {
        // Unarrived fixed at 15:30 with 5m window: at 15:33 -> HOLD_FOR_FIXED; at 15:35 -> FIXED_WINDOW_CLOSED
        QueuedSession unarrivedFixed = fixed(99, 99, 99, hm(15, 30), 10, false);
        QueuedSession arrivedLive = live(7, 7, 7, 1, 10, true);

        CallDecision at1533 = RoomScheduler.chooseNext(
                new RoomState(hm(15, 33), hm(21, 0), 2, 5, 2, OccupiedState.free(),
                        List.of(unarrivedFixed, arrivedLive), Set.of()),
                DurationStats.PLANNED_ONLY);
        assertEquals(CallDecisionKind.HOLD_FOR_FIXED, at1533.kind());
        assertEquals(99L, at1533.sessionId());

        CallDecision at1535 = RoomScheduler.chooseNext(
                new RoomState(hm(15, 35), hm(21, 0), 2, 5, 2, OccupiedState.free(),
                        List.of(unarrivedFixed, arrivedLive), Set.of()),
                DurationStats.PLANNED_ONLY);
        assertEquals(CallDecisionKind.FIXED_WINDOW_CLOSED, at1535.kind());
        assertEquals(99L, at1535.sessionId());
    }

    @Test
    void chooseNextSkipsUnarrivedGuestsAndGuestsBusyInAnotherRoom() {
        // #1 is unarrived, #2 is busy in another Room, #3 is arrived & free -> chooses #3
        RoomState state = new RoomState(
                hm(15, 10), hm(21, 0), 2, 5, 2,
                OccupiedState.free(),
                List.of(
                        live(101, 1, 1, 1, 10, false),
                        live(102, 2, 2, 2, 10, true),
                        live(103, 3, 3, 3, 10, true)),
                Set.of(2L));

        CallDecision decision = RoomScheduler.chooseNext(state, DurationStats.PLANNED_ONLY);
        assertEquals(CallDecisionKind.CALL, decision.kind());
        assertEquals(103L, decision.sessionId());
    }

    // ---- R6 Fixed-Time Offering & Live Queue Cutoff --------------------------------------------------

    @Test
    void offeredFixedTimesRespectClosingLiveQueueEndReservationsAndHourlyCap() {
        // Room open until 18:00, changeover 2m, max 2 fixed/hour, 10m shoot.
        // Live Queue simulated end = 15:24; existing fixed reservations at 16:00-16:12 and 16:20-16:32 (2 in 16:xx!).
        List<FixedReservation> existing = List.of(
                new FixedReservation(hm(16, 0), hm(16, 12)),
                new FixedReservation(hm(16, 20), hm(16, 32)));

        List<Integer> offered = RoomScheduler.offeredFixedStarts(
                hm(15, 0), hm(18, 0), hm(15, 24), 10, 2, 2, existing);

        // No slot before liveQueueEnd (15:24); first 5-min mark at/after 15:24 is 15:25
        assertTrue(offered.contains(hm(15, 25)));
        assertFalse(offered.contains(hm(15, 20)));
        // Hour 16:xx already has 2 fixed reservations -> NO 16:xx slots offered
        assertTrue(offered.stream().noneMatch(m -> m / 60 == 16));
        // Hour 17:xx is free up to 17:45 (17:45 + 10 + 2 = 17:57 <= 18:00), 17:50 excluded (18:02 > 18:00)
        assertTrue(offered.contains(hm(17, 0)));
        assertTrue(offered.contains(hm(17, 45)));
        assertFalse(offered.contains(hm(17, 50)));
    }

    @Test
    void liveQueueClosesWhenSimulatedEndPassesClosingTime() {
        assertTrue(RoomScheduler.acceptsLiveBooking(hm(20, 45), hm(21, 0), 10, 2));  // 20:57 <= 21:00
        assertFalse(RoomScheduler.acceptsLiveBooking(hm(20, 50), hm(21, 0), 10, 2)); // 21:02 > 21:00
    }

    // ---- R7 Historical Stats, Remind +2m Push-Back & 5-Min Wait Range --------------------------------

    @Test
    void historicalDurationStatsFallBackBelow30AndFilterOutliersAt30Plus() {
        // 29 samples -> falls back to planned length (10)
        List<Integer> under30 = new ArrayList<>();
        for (int i = 0; i < 29; i++) under30.add(14);
        DurationStats small = DurationStats.fromSamples(10, under30);
        assertEquals(10, small.typicalFor(10));
        assertEquals(10, small.safeFor(10));

        // 30 valid samples (8..15) + outliers (1 min and 35 min for planned 10m -> ignored)
        List<Integer> samples = new ArrayList<>();
        samples.add(1);   // < 2 ignored
        samples.add(35);  // > 3 * 10 ignored
        for (int i = 0; i < 20; i++) samples.add(10);
        for (int i = 0; i < 7; i++) samples.add(12);
        for (int i = 0; i < 3; i++) samples.add(15);

        DurationStats stats = DurationStats.fromSamples(10, samples);
        assertEquals(10, stats.typicalFor(10));
        assertEquals(12, stats.safeFor(10));
    }

    @Test
    void overdueRemindSessionPushesEstimatesBackTwoMinutesAndProducesFiveMinRange() {
        // REMIND session at 15:10 -> treated as ending at 15:10 + 2 = 15:12 + 2m changeover = 15:14
        RoomState state = new RoomState(
                hm(15, 10), hm(21, 0), 2, 5, 2,
                OccupiedState.remind(),
                List.of(
                        live(1, 1, 1, 1, 10, true),
                        live(2, 2, 2, 2, 10, true)),
                Set.of());

        TimelineResult result = RoomScheduler.simulate(state, DurationStats.PLANNED_ONLY);
        assertEquals(hm(15, 14), result.startFor(1));
        assertEquals(hm(15, 26), result.startFor(2));

        WaitRange waitForNew = RoomScheduler.waitEstimateForNewLive(state, DurationStats.PLANNED_ONLY);
        // After #1 (15:14-15:26) and #2 (15:26-15:38), new live waits 28m -> 5-min band [25, 30]
        assertEquals(25, waitForNew.minMinutes());
        assertEquals(30, waitForNew.maxMinutes());
    }

    @Test
    void busyEveningSimulationNeverOverlapsActiveSessions() {
        // Mix of 8 live sessions + 3 fixed sessions across 17:00-21:00
        List<QueuedSession> sessions = List.of(
                live(1, 1, 1, 1, 10, true),
                live(2, 2, 2, 2, 15, true),
                live(3, 3, 3, 3, 7, true),
                live(4, 4, 4, 4, 10, true),
                live(5, 5, 5, 5, 20, true),
                live(6, 6, 6, 6, 10, true),
                live(7, 7, 7, 7, 10, true),
                live(8, 8, 8, 8, 7, true),
                fixed(91, 91, 91, hm(17, 30), 10, true),
                fixed(92, 92, 92, hm(18, 15), 15, true),
                fixed(93, 93, 93, hm(19, 0), 10, true));

        RoomState state = new RoomState(
                hm(17, 0), hm(21, 0), 2, 5, 2,
                OccupiedState.free(), sessions, Set.of());

        TimelineResult result = RoomScheduler.simulate(state, DurationStats.PLANNED_ONLY);
        assertEquals(sessions.size(), result.starts().size());

        // Verify strict non-overlap (including 2m changeover) between every consecutive scheduled session
        int prevEnd = -1;
        for (ScheduledStart s : result.starts()) {
            QueuedSession orig = sessions.stream().filter(q -> q.sessionId() == s.sessionId()).findFirst().orElseThrow();
            assertTrue(s.startMinute() >= prevEnd,
                    "Session " + s.sessionId() + " overlapped previous session end " + prevEnd);
            prevEnd = s.startMinute() + orig.durationMinutes() + 2;
        }
    }
}
