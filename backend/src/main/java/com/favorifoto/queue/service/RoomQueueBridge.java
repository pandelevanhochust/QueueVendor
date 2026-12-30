package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.domain.scheduler.RoomScheduler;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.CallDecision;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.DurationStats;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.OccupiedState;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.QueuedSession;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.RoomState;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.TimelineResult;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.WaitRange;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.BookingType;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.repo.StudioRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Bridges persisted Studio/OperatingDay/Room/Booking/Session entities into the pure {@link RoomScheduler} engine.
 */
@Component
public class RoomQueueBridge {
    public record RoomEvaluation(
            RoomState state,
            DurationStats stats,
            CallDecision callDecision,
            TimelineResult typicalTimeline,
            TimelineResult safeTimeline,
            WaitRange waitForNewLive,
            boolean acceptsLiveBooking,
            Session calledSession,
            boolean callTimedOut) {}

    private final StudioRepository studioRepo;
    private final RoomRepository roomRepo;
    private final BookingRepository bookingRepo;
    private final SessionRepository sessionRepo;

    public RoomQueueBridge(
            StudioRepository studioRepo,
            RoomRepository roomRepo,
            BookingRepository bookingRepo,
            SessionRepository sessionRepo) {
        this.studioRepo = studioRepo;
        this.roomRepo = roomRepo;
        this.bookingRepo = bookingRepo;
        this.sessionRepo = sessionRepo;
    }

    public DurationStats loadDurationStats(long studioId, long roomId) {
        List<Session> completed = sessionRepo
                .findTop100ByStudioIdAndRoomIdAndStatusAndStartedAtIsNotNullAndFinishedAtIsNotNullOrderByFinishedAtDesc(
                        studioId, roomId, SessionStatus.DONE);
        if (completed.isEmpty()) {
            return DurationStats.PLANNED_ONLY;
        }
        Map<Integer, List<Integer>> samplesByPlanned = new HashMap<>();
        for (Session s : completed) {
            long realMin = Duration.between(s.getStartedAt(), s.getFinishedAt()).toMinutes();
            samplesByPlanned.computeIfAbsent(s.getDurationMinutes(), k -> new ArrayList<>())
                    .add((int) realMin);
        }
        return DurationStats.fromSamplesByPlanned(samplesByPlanned);
    }

    public RoomEvaluation evaluateRoom(
            Studio studio,
            OperatingDay day,
            Room room,
            Map<Long, Booking> bookingsById,
            List<Session> daySessions,
            Instant now) {
        int openMin = toMinutes(day.getOpenTime());
        int closeMin = toMinutes(day.getCloseTime());
        int nowMin = Math.max(openMin, toDayMinute(day, now));
        int arrivalWindow = studio != null ? studio.getArrivalWindowMinutes() : 5;
        int callTimeout = studio != null ? studio.getCallTimeoutMinutes() : 3;

        Set<Long> busyInOtherRooms = new HashSet<>();
        Session onAirOrRemind = null;
        Session calledSession = null;
        Instant lastFinishedAt = null;
        List<QueuedSession> waiting = new ArrayList<>();

        for (Session s : daySessions) {
            boolean isActiveOrCalled = s.getStatus() == SessionStatus.ON_AIR
                    || s.getStatus() == SessionStatus.REMIND
                    || (s.getStatus() == SessionStatus.WAITING && s.getCalledAt() != null);
            if (!s.getRoomId().equals(room.getId())) {
                if (isActiveOrCalled) {
                    busyInOtherRooms.add(s.getBookingId());
                }
                continue;
            }
            if (s.getStatus() == SessionStatus.ON_AIR || s.getStatus() == SessionStatus.REMIND) {
                onAirOrRemind = s;
            } else if (s.getStatus() == SessionStatus.WAITING && s.getCalledAt() != null) {
                calledSession = s;
            } else if (s.getStatus() == SessionStatus.WAITING) {
                Booking b = bookingsById.get(s.getBookingId());
                boolean isFixed = b == null || b.getType() == BookingType.FIXED_TIME;
                int ticket = b != null ? b.getTicketNumber() : 0;
                boolean arrived = b != null && b.getArrivedAt() != null;
                waiting.add(new QueuedSession(
                        s.getId(),
                        s.getBookingId(),
                        ticket,
                        isFixed,
                        isFixed ? toMinutes(s.getScheduledStart()) : null,
                        s.getQueuePosition(),
                        s.getDurationMinutes(),
                        arrived));
            } else if (s.getStatus() == SessionStatus.DONE && s.getFinishedAt() != null) {
                if (lastFinishedAt == null || s.getFinishedAt().isAfter(lastFinishedAt)) {
                    lastFinishedAt = s.getFinishedAt();
                }
            }
        }

        OccupiedState occupied;
        if (onAirOrRemind != null) {
            if (onAirOrRemind.getStatus() == SessionStatus.REMIND) {
                occupied = OccupiedState.remind();
            } else {
                int startedMin = onAirOrRemind.getStartedAt() != null
                        ? toDayMinute(day, onAirOrRemind.getStartedAt())
                        : nowMin;
                occupied = OccupiedState.onAir(startedMin, onAirOrRemind.getDurationMinutes());
            }
        } else if (calledSession != null) {
            occupied = OccupiedState.called(calledSession.getDurationMinutes());
        } else if (lastFinishedAt != null) {
            occupied = OccupiedState.freeAfterFinish(toDayMinute(day, lastFinishedAt));
        } else {
            occupied = OccupiedState.free();
        }

        RoomState state = new RoomState(
                nowMin,
                closeMin,
                room.getChangeoverMinutes(),
                arrivalWindow,
                room.getMaxFixedPerHour(),
                occupied,
                waiting,
                busyInOtherRooms);

        DurationStats stats = loadDurationStats(day.getStudioId(), room.getId());
        CallDecision decision = RoomScheduler.chooseNext(state, stats);
        TimelineResult typical = RoomScheduler.simulate(state, stats);
        TimelineResult safe = RoomScheduler.simulateSafe(state, stats);
        int singleLen = SessionDurationPolicy.single(room);
        WaitRange waitForNew = RoomScheduler.waitEstimateForNewLive(state, stats, singleLen);
        boolean acceptsLive = RoomScheduler.acceptsLiveBooking(
                safe.liveQueueEndMinute(), closeMin, singleLen, room.getChangeoverMinutes());

        boolean callTimedOut = calledSession != null
                && calledSession.getCalledAt() != null
                && !now.isBefore(calledSession.getCalledAt().plus(Duration.ofMinutes(callTimeout)));

        return new RoomEvaluation(
                state, stats, decision, typical, safe, waitForNew, acceptsLive, calledSession, callTimedOut);
    }

    /**
     * Recalculates and persists estimated {@code scheduledStart} for all WAITING LIVE Sessions in {@code roomIds}
     * so Board views, QR Links, and the 1-hour auto-cancel anchor always stay accurate.
     */
    public void recalculateLiveEstimatedStarts(long studioId, OperatingDay day, Set<Long> roomIds, Instant now) {
        if (roomIds == null || roomIds.isEmpty()) return;
        Studio studio = studioRepo.findById(studioId).orElse(null);
        List<Session> daySessions = sessionRepo
                .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId())) {
            bookingsById.put(b.getId(), b);
        }
        boolean anyChanged = false;
        int openMin = toMinutes(day.getOpenTime());
        int closeMin = toMinutes(day.getCloseTime());
        for (Long rid : roomIds) {
            Room room = roomRepo.findByIdAndStudioId(rid, studioId).orElse(null);
            if (room == null) continue;
            RoomEvaluation eval = evaluateRoom(studio, day, room, bookingsById, daySessions, now);
            Map<Long, Integer> estStarts = eval.typicalTimeline().startMap();
            for (Session s : daySessions) {
                if (!s.getRoomId().equals(rid) || s.getStatus() != SessionStatus.WAITING) continue;
                Booking b = bookingsById.get(s.getBookingId());
                if (b == null || b.getType() != BookingType.LIVE) continue;
                Integer estMin = estStarts.get(s.getId());
                if (estMin != null) {
                    int maxStart = Math.max(openMin, closeMin - s.getDurationMinutes());
                    int clamped = Math.max(openMin, Math.min(maxStart, estMin));
                    LocalTime estTime = fromMinutes(clamped);
                    if (!estTime.equals(s.getScheduledStart())) {
                        s.setScheduledStart(estTime);
                        sessionRepo.save(s);
                        anyChanged = true;
                    }
                }
            }
        }
        if (anyChanged) {
            sessionRepo.flush();
        }
    }

    public Map<String, Object> toRoomQueueView(Room room, RoomEvaluation eval) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("roomId", room.getId());
        out.put("decisionKind", eval.callDecision().kind().name());
        out.put("recommendedSessionId", eval.callDecision().sessionId());
        out.put("recommendedBookingId", eval.callDecision().bookingId());
        out.put("recommendedTicketNumber", eval.callDecision().ticketNumber());
        out.put("calledSessionId", eval.calledSession() != null ? eval.calledSession().getId() : null);
        out.put("callTimedOut", eval.callTimedOut());
        out.put("waitRangeMin", eval.waitForNewLive().minMinutes());
        out.put("waitRangeMax", eval.waitForNewLive().maxMinutes());
        out.put("acceptsLiveBooking", eval.acceptsLiveBooking());
        out.put("liveQueueEndMinute", eval.safeTimeline().liveQueueEndMinute());
        return out;
    }

    public static int toDayMinute(OperatingDay day, Instant instant) {
        ZonedDateTime zdt = instant.atZone(ClockConfig.STUDIO_ZONE);
        if (zdt.toLocalDate().isBefore(day.getDayDate())) {
            return 0;
        }
        if (zdt.toLocalDate().isAfter(day.getDayDate())) {
            return 24 * 60;
        }
        return zdt.getHour() * 60 + zdt.getMinute();
    }

    public static int toMinutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    public static LocalTime fromMinutes(int totalMinutes) {
        int clamped = Math.max(0, Math.min(23 * 60 + 59, totalMinutes));
        return LocalTime.of(clamped / 60, clamped % 60);
    }
}
