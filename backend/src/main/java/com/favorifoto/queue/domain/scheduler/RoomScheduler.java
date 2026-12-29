package com.favorifoto.queue.domain.scheduler;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure, framework-free Room timeline simulator, R4 Call-Next scheduler, R6 fixed-time availability filter,
 * and R7 5-minute Wait Estimate calculator. Zero Spring, JPA, or database dependencies.
 */
public final class RoomScheduler {
    public static final int REMIND_OVERDUE_EXTEND_MINUTES = 2;
    public static final int MIN_VALID_SAMPLE_MINUTES = 2;
    public static final int MIN_HISTORY_SAMPLES = 30;
    public static final int FIXED_OFFER_STEP_MINUTES = 5;
    public static final int WAIT_RANGE_ROUND_MINUTES = 5;

    private RoomScheduler() {}

    /** Current occupancy of the Room before the next waiting Session can begin. */
    public record OccupiedState(Kind kind, int startedAtMinute, int plannedDurationMinutes, Integer lastFinishedAtMinute) {
        public enum Kind { FREE, ON_AIR, REMIND, CALLED }

        public static OccupiedState free() {
            return new OccupiedState(Kind.FREE, 0, 0, null);
        }

        public static OccupiedState freeAfterFinish(int lastFinishedAtMinute) {
            return new OccupiedState(Kind.FREE, 0, 0, lastFinishedAtMinute);
        }

        public static OccupiedState onAir(int startedAtMinute, int plannedDurationMinutes) {
            return new OccupiedState(Kind.ON_AIR, startedAtMinute, plannedDurationMinutes, null);
        }

        public static OccupiedState remind() {
            return new OccupiedState(Kind.REMIND, 0, 0, null);
        }

        public static OccupiedState called(int plannedDurationMinutes) {
            return new OccupiedState(Kind.CALLED, 0, plannedDurationMinutes, null);
        }

        public boolean isOccupied() {
            return kind != Kind.FREE;
        }
    }

    /** A waiting Session competing for this Room's timeline. */
    public record QueuedSession(
            long sessionId,
            long bookingId,
            int ticketNumber,
            boolean fixedTime,
            Integer promisedStartMinute,
            Integer queuePosition,
            int durationMinutes,
            boolean arrived) {}

    /** Input snapshot for a single Room at a point in time (all minutes are minutes from 00:00 GMT+7). */
    public record RoomState(
            int nowMinute,
            int closeMinute,
            int changeoverMinutes,
            int arrivalWindowMinutes,
            int maxFixedPerHour,
            OccupiedState occupied,
            List<QueuedSession> waitingSessions,
            Set<Long> busyBookingIdsInOtherRooms) {
        public RoomState {
            waitingSessions = waitingSessions == null ? List.of() : List.copyOf(waitingSessions);
            busyBookingIdsInOtherRooms = busyBookingIdsInOtherRooms == null ? Set.of() : Set.copyOf(busyBookingIdsInOtherRooms);
        }
    }

    /** Half-open reserved interval [startMinute, endMinute) for an unreleased fixed reservation (length + changeover). */
    public record FixedReservation(int startMinute, int endMinute) {
        public boolean overlaps(int start, int end) {
            return start < endMinute && startMinute < end;
        }
    }

    /** Historical median (typical) and p90 (safe) duration lookup keyed by planned length. */
    public static final class DurationStats {
        public static final DurationStats PLANNED_ONLY = new DurationStats(Map.of(), Map.of());

        private final Map<Integer, Integer> typicalByPlanned;
        private final Map<Integer, Integer> safeByPlanned;

        public DurationStats(Map<Integer, Integer> typicalByPlanned, Map<Integer, Integer> safeByPlanned) {
            this.typicalByPlanned = Map.copyOf(typicalByPlanned);
            this.safeByPlanned = Map.copyOf(safeByPlanned);
        }

        public static DurationStats fromSamples(int plannedMinutes, List<Integer> rawRealMinutes) {
            return fromSamplesByPlanned(Map.of(plannedMinutes, rawRealMinutes));
        }

        public static DurationStats fromSamplesByPlanned(Map<Integer, List<Integer>> samplesByPlanned) {
            Map<Integer, Integer> typical = new HashMap<>();
            Map<Integer, Integer> safe = new HashMap<>();
            for (Map.Entry<Integer, List<Integer>> entry : samplesByPlanned.entrySet()) {
                int planned = entry.getKey();
                int maxValid = planned * 3;
                List<Integer> valid = new ArrayList<>();
                if (entry.getValue() != null) {
                    for (Integer m : entry.getValue()) {
                        if (m != null && m >= MIN_VALID_SAMPLE_MINUTES && m <= maxValid) {
                            valid.add(m);
                        }
                    }
                }
                if (valid.size() < MIN_HISTORY_SAMPLES) {
                    typical.put(planned, planned);
                    safe.put(planned, planned);
                } else {
                    valid.sort(Integer::compareTo);
                    typical.put(planned, percentile(valid, 0.50));
                    safe.put(planned, percentile(valid, 0.90));
                }
            }
            return new DurationStats(typical, safe);
        }

        public int typicalFor(int plannedMinutes) {
            return typicalByPlanned.getOrDefault(plannedMinutes, plannedMinutes);
        }

        public int safeFor(int plannedMinutes) {
            return safeByPlanned.getOrDefault(plannedMinutes, plannedMinutes);
        }

        private static int percentile(List<Integer> sorted, double p) {
            int idx = (int) Math.ceil(p * sorted.size()) - 1;
            idx = Math.max(0, Math.min(sorted.size() - 1, idx));
            return sorted.get(idx);
        }
    }

    public enum CallDecisionKind {
        ROOM_OCCUPIED,
        CALL,
        HOLD_FOR_FIXED,
        FIXED_WINDOW_CLOSED,
        IDLE
    }

    public record CallDecision(CallDecisionKind kind, Long sessionId, Long bookingId, Integer ticketNumber) {
        public static CallDecision roomOccupied() {
            return new CallDecision(CallDecisionKind.ROOM_OCCUPIED, null, null, null);
        }

        public static CallDecision idle() {
            return new CallDecision(CallDecisionKind.IDLE, null, null, null);
        }

        public static CallDecision of(CallDecisionKind kind, QueuedSession s) {
            return new CallDecision(kind, s.sessionId(), s.bookingId(), s.ticketNumber());
        }
    }

    public record ScheduledStart(long sessionId, int startMinute) {}

    public record TimelineResult(List<ScheduledStart> starts, int liveQueueEndMinute, int roomEndMinute) {
        public Integer startFor(long sessionId) {
            for (ScheduledStart s : starts) {
                if (s.sessionId() == sessionId) return s.startMinute();
            }
            return null;
        }

        public Map<Long, Integer> startMap() {
            Map<Long, Integer> map = new LinkedHashMap<>();
            for (ScheduledStart s : starts) {
                map.put(s.sessionId(), s.startMinute());
            }
            return map;
        }
    }

    public record WaitRange(int minMinutes, int maxMinutes) {}

    // ---- R4: Choosing the next Session to Call -------------------------------------------------------

    /**
     * Runs Rule R4 at {@code state.nowMinute()} to decide which waiting Session Staff should call next.
     * Enforces Arrival and skips Guests currently called or shooting in another Room.
     */
    public static CallDecision chooseNext(RoomState state, DurationStats stats) {
        DurationStats effectiveStats = stats == null ? DurationStats.PLANNED_ONLY : stats;
        if (state.occupied().isOccupied()) {
            return CallDecision.roomOccupied();
        }

        int now = state.nowMinute();
        int window = Math.max(0, state.arrivalWindowMinutes());
        int changeover = Math.max(0, state.changeoverMinutes());

        List<QueuedSession> fixedQueue = sortedFixed(state.waitingSessions());
        List<QueuedSession> liveQueue = sortedLive(state.waitingSessions());

        QueuedSession earliestFixed = fixedQueue.isEmpty() ? null : fixedQueue.get(0);

        // Step 1: If earliest fixed exists and fixed.start <= now
        if (earliestFixed != null && earliestFixed.promisedStartMinute() <= now) {
            boolean busyElsewhere = state.busyBookingIdsInOtherRooms().contains(earliestFixed.bookingId());
            if (earliestFixed.arrived() && !busyElsewhere) {
                return CallDecision.of(CallDecisionKind.CALL, earliestFixed);
            }
            if (earliestFixed.arrived() && busyElsewhere) {
                // Present Guest busy in another Room: hold unless window closed? Never penalize a present Guest.
                return CallDecision.of(CallDecisionKind.HOLD_FOR_FIXED, earliestFixed);
            }
            if (now < earliestFixed.promisedStartMinute() + window) {
                return CallDecision.of(CallDecisionKind.HOLD_FOR_FIXED, earliestFixed);
            }
            return CallDecision.of(CallDecisionKind.FIXED_WINDOW_CLOSED, earliestFixed);
        }

        // Step 2: Scan Live Queue in order for the first arrived, non-busy Session that fits before fixed.start + window
        for (QueuedSession live : liveQueue) {
            if (!live.arrived()) continue;
            if (state.busyBookingIdsInOtherRooms().contains(live.bookingId())) continue;
            int safeLen = effectiveStats.safeFor(live.durationMinutes());
            if (earliestFixed == null
                    || now + safeLen + changeover <= earliestFixed.promisedStartMinute() + window) {
                return CallDecision.of(CallDecisionKind.CALL, live);
            }
        }

        // Step 3: None fits -> hold if a fixed Session is coming up, otherwise idle
        if (earliestFixed != null) {
            return CallDecision.of(CallDecisionKind.HOLD_FOR_FIXED, earliestFixed);
        }
        return CallDecision.idle();
    }

    // ---- R7: Full-Room Timeline Simulation & Wait Estimate ------------------------------------------

    /**
     * Simulates the Room's timeline assuming waiting Guests will arrive (cautious R7 model) using safe durations
     * for R4 fit checks and the requested duration mode for advancing the simulated clock.
     */
    public static TimelineResult simulate(RoomState state, DurationStats stats) {
        return simulateInternal(state, stats, false);
    }

    public static TimelineResult simulateSafe(RoomState state, DurationStats stats) {
        return simulateInternal(state, stats, true);
    }

    private static TimelineResult simulateInternal(RoomState state, DurationStats stats, boolean useSafeLengths) {
        DurationStats effectiveStats = stats == null ? DurationStats.PLANNED_ONLY : stats;
        int changeover = Math.max(0, state.changeoverMinutes());
        int window = Math.max(0, state.arrivalWindowMinutes());

        int cursor = roomFreeMinute(state.nowMinute(), state.occupied(), changeover, effectiveStats, useSafeLengths);

        List<QueuedSession> fixedQueue = new ArrayList<>(sortedFixed(state.waitingSessions()));
        List<QueuedSession> liveQueue = new ArrayList<>(sortedLive(state.waitingSessions()));
        List<ScheduledStart> scheduled = new ArrayList<>(fixedQueue.size() + liveQueue.size());

        int liveEndMinute = cursor;

        while (!fixedQueue.isEmpty() || !liveQueue.isEmpty()) {
            QueuedSession earliestFixed = fixedQueue.isEmpty() ? null : fixedQueue.get(0);

            // Step 1: If fixed is due (fixed.start <= cursor), run it next
            if (earliestFixed != null && earliestFixed.promisedStartMinute() <= cursor) {
                fixedQueue.remove(0);
                scheduled.add(new ScheduledStart(earliestFixed.sessionId(), cursor));
                int len = durationOf(earliestFixed.durationMinutes(), effectiveStats, useSafeLengths);
                cursor = cursor + len + changeover;
                if (liveQueue.isEmpty() && earliestFixed.promisedStartMinute() <= liveEndMinute) {
                    liveEndMinute = Math.max(liveEndMinute, cursor);
                }
                continue;
            }

            // Step 2: Find first Live Session that fits before earliestFixed.start + window
            int pickedIdx = -1;
            for (int i = 0; i < liveQueue.size(); i++) {
                QueuedSession live = liveQueue.get(i);
                int safeLen = effectiveStats.safeFor(live.durationMinutes());
                if (earliestFixed == null
                        || cursor + safeLen + changeover <= earliestFixed.promisedStartMinute() + window) {
                    pickedIdx = i;
                    break;
                }
            }

            if (pickedIdx >= 0) {
                QueuedSession live = liveQueue.remove(pickedIdx);
                scheduled.add(new ScheduledStart(live.sessionId(), cursor));
                int len = durationOf(live.durationMinutes(), effectiveStats, useSafeLengths);
                cursor = cursor + len + changeover;
                liveEndMinute = Math.max(liveEndMinute, cursor);
                continue;
            }

            // Step 3: Hold until earliestFixed.start and run it
            if (earliestFixed != null) {
                fixedQueue.remove(0);
                cursor = Math.max(cursor, earliestFixed.promisedStartMinute());
                scheduled.add(new ScheduledStart(earliestFixed.sessionId(), cursor));
                int len = durationOf(earliestFixed.durationMinutes(), effectiveStats, useSafeLengths);
                cursor = cursor + len + changeover;
            }
        }

        return new TimelineResult(scheduled, liveEndMinute, cursor);
    }

    /** Computes the 5-minute rounded Wait Estimate range for a specific waiting Session. */
    public static WaitRange waitEstimateForSession(long sessionId, RoomState state, DurationStats stats) {
        TimelineResult typical = simulate(state, stats);
        TimelineResult safe = simulateSafe(state, stats);
        Integer typStart = typical.startFor(sessionId);
        Integer safeStart = safe.startFor(sessionId);
        int minWait = typStart == null ? 0 : Math.max(0, typStart - state.nowMinute());
        int maxWait = safeStart == null ? minWait : Math.max(minWait, safeStart - state.nowMinute());
        return toFiveMinuteRange(minWait, maxWait);
    }

    /** Computes the 5-minute rounded Wait Estimate range for a brand-new Live Booking joining this Room now. */
    public static WaitRange waitEstimateForNewLive(RoomState state, DurationStats stats) {
        return waitEstimateForNewLive(state, stats, 10);
    }

    /**
     * Computes the 5-minute rounded Wait Estimate range for a brand-new Live Booking of {@code plannedMinutes}
     * joining this Room now, accurately accounting for upcoming blocking Fixed-Time appointments.
     */
    public static WaitRange waitEstimateForNewLive(RoomState state, DurationStats stats, int plannedMinutes) {
        long syntheticId = -999_999L;
        int nextPos = 1;
        for (QueuedSession s : state.waitingSessions()) {
            if (!s.fixedTime() && s.queuePosition() != null) {
                nextPos = Math.max(nextPos, s.queuePosition() + 1);
            }
        }
        List<QueuedSession> withNew = new ArrayList<>(state.waitingSessions().size() + 1);
        withNew.addAll(state.waitingSessions());
        withNew.add(new QueuedSession(syntheticId, -999_999L, 0, false, null, nextPos, Math.max(5, plannedMinutes), true));
        RoomState extended = new RoomState(
                state.nowMinute(),
                state.closeMinute(),
                state.changeoverMinutes(),
                state.arrivalWindowMinutes(),
                state.maxFixedPerHour(),
                state.occupied(),
                withNew,
                state.busyBookingIdsInOtherRooms());
        return waitEstimateForSession(syntheticId, extended, stats);
    }

    /** Computes the 5-minute rounded Wait Estimate from pre-computed typical and safe timelines. */
    public static WaitRange waitEstimateFromTimelines(
            long sessionId, int nowMinute, TimelineResult typical, TimelineResult safe) {
        Integer typStart = typical.startFor(sessionId);
        Integer safeStart = safe.startFor(sessionId);
        int minWait = typStart == null ? 0 : Math.max(0, typStart - nowMinute);
        int maxWait = safeStart == null ? minWait : Math.max(minWait, safeStart - nowMinute);
        return toFiveMinuteRange(minWait, maxWait);
    }

    public static WaitRange toFiveMinuteRange(int rawMinWait, int rawMaxWait) {
        int clampedMin = Math.max(0, rawMinWait);
        int clampedMax = Math.max(clampedMin, rawMaxWait);
        int low = (clampedMin / WAIT_RANGE_ROUND_MINUTES) * WAIT_RANGE_ROUND_MINUTES;
        int high = ((clampedMax + WAIT_RANGE_ROUND_MINUTES - 1) / WAIT_RANGE_ROUND_MINUTES) * WAIT_RANGE_ROUND_MINUTES;
        if (high <= low) {
            high = low + WAIT_RANGE_ROUND_MINUTES;
        }
        return new WaitRange(low, high);
    }

    // ---- R6: Offering Fixed Times & Live Queue Cutoff ------------------------------------------------

    /**
     * Returns all 5-minute start marks eligible for a Fixed-Time Booking under all 4 R6 rules:
     * 1) start + duration + changeover <= closeMinute
     * 2) [start, start + duration + changeover) overlaps no existing FixedReservation
     * 3) start >= liveQueueEndMinute (never delays an already-waiting Live Guest)
     * 4) fewer than maxFixedPerHour existing FixedReservations start in that clock hour
     */
    public static List<Integer> offeredFixedStarts(
            int earliestStartMinute,
            int closeMinute,
            int liveQueueEndMinute,
            int durationMinutes,
            int changeoverMinutes,
            int maxFixedPerHour,
            List<FixedReservation> existingFixedReservations) {
        if (maxFixedPerHour <= 0) return List.of();
        int block = durationMinutes + Math.max(0, changeoverMinutes);
        int floorStart = Math.max(earliestStartMinute, liveQueueEndMinute);
        int firstGrid = ((floorStart + FIXED_OFFER_STEP_MINUTES - 1) / FIXED_OFFER_STEP_MINUTES) * FIXED_OFFER_STEP_MINUTES;

        Map<Integer, Integer> fixedCountByHour = new HashMap<>();
        List<FixedReservation> reservations = existingFixedReservations == null ? List.of() : existingFixedReservations;
        for (FixedReservation r : reservations) {
            fixedCountByHour.merge(r.startMinute() / 60, 1, Integer::sum);
        }

        List<Integer> offered = new ArrayList<>();
        for (int start = firstGrid; start + block <= closeMinute; start += FIXED_OFFER_STEP_MINUTES) {
            int hour = start / 60;
            if (fixedCountByHour.getOrDefault(hour, 0) >= maxFixedPerHour) {
                continue;
            }
            int end = start + block;
            boolean overlaps = false;
            for (FixedReservation r : reservations) {
                if (r.overlaps(start, end)) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) {
                offered.add(start);
            }
        }
        return offered;
    }

    /** True when adding a Live Session of {@code durationMinutes} + changeover still finishes by closing time. */
    public static boolean acceptsLiveBooking(
            int simulatedLiveQueueEndMinute,
            int closeMinute,
            int durationMinutes,
            int changeoverMinutes) {
        return simulatedLiveQueueEndMinute + durationMinutes + Math.max(0, changeoverMinutes) <= closeMinute;
    }

    // ---- Internal helpers ----------------------------------------------------------------------------

    private static int roomFreeMinute(
            int now,
            OccupiedState occupied,
            int changeover,
            DurationStats stats,
            boolean useSafe) {
        if (occupied == null || occupied.kind() == OccupiedState.Kind.FREE) {
            if (occupied != null && occupied.lastFinishedAtMinute() != null) {
                return Math.max(now, occupied.lastFinishedAtMinute() + changeover);
            }
            return now;
        }
        return switch (occupied.kind()) {
            case ON_AIR -> {
                int len = durationOf(occupied.plannedDurationMinutes(), stats, useSafe);
                yield Math.max(now, occupied.startedAtMinute() + len) + changeover;
            }
            case REMIND -> now + REMIND_OVERDUE_EXTEND_MINUTES + changeover;
            case CALLED -> {
                int len = durationOf(occupied.plannedDurationMinutes(), stats, useSafe);
                yield now + len + changeover;
            }
            case FREE -> now;
        };
    }

    private static int durationOf(int planned, DurationStats stats, boolean useSafe) {
        return useSafe ? stats.safeFor(planned) : stats.typicalFor(planned);
    }

    private static List<QueuedSession> sortedFixed(List<QueuedSession> all) {
        return all.stream()
                .filter(s -> s.fixedTime() && s.promisedStartMinute() != null)
                .sorted(Comparator.comparingInt(QueuedSession::promisedStartMinute)
                        .thenComparingInt(QueuedSession::ticketNumber)
                        .thenComparingLong(QueuedSession::sessionId))
                .toList();
    }

    private static List<QueuedSession> sortedLive(List<QueuedSession> all) {
        return all.stream()
                .filter(s -> !s.fixedTime())
                .sorted(Comparator.comparingInt((QueuedSession s) -> s.queuePosition() != null ? s.queuePosition() : Integer.MAX_VALUE)
                        .thenComparingInt(QueuedSession::ticketNumber)
                        .thenComparingLong(QueuedSession::sessionId))
                .toList();
    }
}
