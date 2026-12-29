package com.favorifoto.queue.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.domain.scheduler.RoomScheduler;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.CallDecision;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.CallDecisionKind;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.BookingCheckout;
import com.favorifoto.queue.entity.BookingSource;
import com.favorifoto.queue.entity.BookingType;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.PaymentStatus;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionEvent;
import com.favorifoto.queue.entity.SessionEventAction;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.BookingCheckoutRepository;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.QrLinkRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionEventRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.repo.StudioRepository;
import com.favorifoto.queue.service.BookingPlacement.Segment;
import com.favorifoto.queue.service.BookingPlacement.SegmentInput;
import com.favorifoto.queue.service.RoomQueueBridge.RoomEvaluation;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Normalized Queue Board query & atomic multi-segment Booking service (ADR-0001 & ADR-0002).
 * All queries and mutations are strictly scoped by studioId and locked on today's GMT+7 OperatingDay row.
 */
@Service
public class QueueBoardService {
    private static final Duration NEXT_GUEST_REMINDER_DELAY = Duration.ofMinutes(2);
    private static final Duration UNDO_WINDOW = Duration.ofSeconds(30);
    private static final Set<SessionStatus> LIVE_IN_ROOM_STATUSES = EnumSet.of(SessionStatus.ON_AIR, SessionStatus.REMIND);
    private static final Set<SessionEventAction> UNDOABLE_ACTIONS = EnumSet.of(
            SessionEventAction.ARRIVAL,
            SessionEventAction.CALL,
            SessionEventAction.OVERRIDE_CALL,
            SessionEventAction.START,
            SessionEventAction.FINISH,
            SessionEventAction.MISSED_CALL,
            SessionEventAction.CONVERT_TO_LIVE);
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final OperatingDayService operatingDays;
    private final OperatingDayRepository operatingDayRepo;
    private final StudioRepository studioRepo;
    private final RoomRepository roomRepo;
    private final BookingRepository bookingRepo;
    private final SessionRepository sessionRepo;
    private final SessionEventRepository sessionEventRepo;
    private final QrLinkRepository qrLinkRepo;
    private final BookingCheckoutRepository checkoutRepo;
    private final BookingPlacement placement;
    private final RoomThemeService roomThemes;
    private final RoomQueueBridge queueBridge;
    private final RoomReservationService roomReservations;
    private final QueueSweepService queueSweep;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    private record OverrunResult(Set<Long> bookingIds, Set<Long> sessionIds) {}

    public QueueBoardService(
            OperatingDayService operatingDays,
            OperatingDayRepository operatingDayRepo,
            StudioRepository studioRepo,
            RoomRepository roomRepo,
            BookingRepository bookingRepo,
            SessionRepository sessionRepo,
            SessionEventRepository sessionEventRepo,
            QrLinkRepository qrLinkRepo,
            BookingCheckoutRepository checkoutRepo,
            BookingPlacement placement,
            RoomThemeService roomThemes,
            RoomQueueBridge queueBridge,
            RoomReservationService roomReservations,
            QueueSweepService queueSweep,
            ObjectMapper objectMapper,
            Clock clock) {
        this.operatingDays = operatingDays;
        this.operatingDayRepo = operatingDayRepo;
        this.studioRepo = studioRepo;
        this.roomRepo = roomRepo;
        this.bookingRepo = bookingRepo;
        this.sessionRepo = sessionRepo;
        this.sessionEventRepo = sessionEventRepo;
        this.qrLinkRepo = qrLinkRepo;
        this.checkoutRepo = checkoutRepo;
        this.placement = placement;
        this.roomThemes = roomThemes;
        this.queueBridge = queueBridge;
        this.roomReservations = roomReservations;
        this.queueSweep = queueSweep;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * Reads today's GMT+7 Operating Day board for the Studio, supporting cheap delta polling via ?since=<revision>.
     * Sweeps any ON_AIR Sessions whose server-timestamped duration has elapsed into REMIND before evaluating ?since.
     * Always includes fresh server-derived nextGuestReminders and overrun IDs so time-based warnings surface immediately.
     */
    @Transactional
    public Map<String, Object> getBoard(long studioId, Long sinceRevision) {
        OperatingDay day = operatingDays.getOrCreateToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, false);
        day = queueSweep.sweepStudioDay(studioId, day, now, false);
        if (sinceRevision != null && sinceRevision.equals(day.getRevision())) {
            List<Room> activeRooms = roomRepo.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId).stream()
                    .filter(Room::isActive)
                    .toList();
            List<Booking> bookingRows = bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(
                    studioId, day.getId());
            Map<Long, Booking> bookingsById = new HashMap<>();
            for (Booking b : bookingRows) bookingsById.put(b.getId(), b);
            List<Session> sessionRows = sessionRepo.findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                    studioId, day.getId());
            Studio studio = studioRepo.findById(studioId).orElse(null);
            OverrunResult overruns = computeOverruns(day, sessionRows, now);
            List<Map<String, Object>> reminders = computeNextGuestReminders(activeRooms, bookingsById, sessionRows, now);
            List<Map<String, Object>> roomQueueStates = buildRoomQueueViews(
                    studio, day, activeRooms, bookingsById, sessionRows, now);
            Map<String, Object> latestUndo = findLatestUndoableEvent(studioId, day.getId(), bookingsById, now);
            Map<Long, String> roomNameMap = new HashMap<>();
            for (Room r : activeRooms) roomNameMap.put(r.getId(), r.getName());
            List<Map<String, Object>> pendingCheckouts = checkoutRepo
                    .findPendingVerification(studioId, day.getId(), now).stream()
                    .map(c -> GuestBookingService.toPendingCheckoutView(c, roomNameMap.getOrDefault(c.getRoomId(), "")))
                    .toList();

            Map<String, Object> unchanged = new LinkedHashMap<>();
            unchanged.put("unchanged", true);
            unchanged.put("revision", day.getRevision());
            unchanged.put("serverNow", now.toString());
            unchanged.put("dayDate", day.getDayDate().toString());
            unchanged.put("roomQueueStates", roomQueueStates);
            unchanged.put("latestUndoableEvent", latestUndo);
            unchanged.put("pendingCheckouts", pendingCheckouts);
            unchanged.put("nextGuestReminders", reminders);
            unchanged.put("overrunBookingIds", overruns.bookingIds().stream().sorted().toList());
            unchanged.put("overrunSessionIds", overruns.sessionIds().stream().sorted().toList());
            return unchanged;
        }
        return buildBoardPayload(studioId, day, now);
    }

    /**
     * Records a Guest's Arrival at the counter (idempotent). Logs an undoable ARRIVAL event.
     */
    @Transactional
    public Map<String, Object> recordArrival(long studioId, long bookingId, Long actorAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        Booking booking = bookingRepo.findByIdAndStudioId(bookingId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                        "Không tìm thấy Lượt đặt trong Studio này"));
        if (!booking.getOperatingDayId().equals(day.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_NOT_ACTIVE",
                    "Chỉ có thể xác nhận đến cho Lượt đặt trong Ngày hoạt động hôm nay");
        }

        List<Session> bookingSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(booking.getId());
        List<Long> sessionIds = bookingSessions.stream().map(Session::getId).toList();
        if (booking.getArrivedAt() != null) {
            OverrunResult overruns = computeOverruns(day, bookingSessions, now);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("changed", false);
            out.put("booking", toBookingView(booking, sessionIds, overruns.bookingIds().contains(booking.getId())));
            out.put("board", buildBoardPayload(studioId, day, now));
            out.put("revision", day.getRevision());
            out.put("serverNow", now.toString());
            return out;
        }

        booking.setArrivedAt(now);
        bookingRepo.saveAndFlush(booking);

        Long firstRoomId = bookingSessions.stream()
                .filter(s -> s.getStatus() == SessionStatus.WAITING)
                .map(Session::getRoomId)
                .findFirst()
                .orElse(bookingSessions.isEmpty() ? null : bookingSessions.get(0).getRoomId());
        SessionEvent ev = recordEvent(
                studioId, day.getId(), firstRoomId, booking.getId(), null,
                SessionEventAction.ARRIVAL, actorAccountId,
                Map.of("previousArrivedAt", ""), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        OverrunResult overruns = computeOverruns(day, bookingSessions, now);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("changed", true);
        out.put("eventId", ev.getId());
        out.put("booking", toBookingView(booking, sessionIds, overruns.bookingIds().contains(booking.getId())));
        out.put("board", buildBoardPayload(studioId, day, now));
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
        return out;
    }

    /**
     * Runs R4 chooseNext for a Room (or honors an explicit sessionId with override=true, logging OVERRIDE_CALL).
     * Sets calledAt while keeping SessionStatus = WAITING; enforces one active/called Session per Room and per Booking.
     * Safe to retry when the target (or any Session in the Room for auto-call) is already called.
     */
    @Transactional
    public Map<String, Object> callNext(
            long studioId, long roomId, Long requestedSessionId, boolean override, Long actorAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        Room room = roomRepo.findByIdAndStudioId(roomId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND",
                        "Không tìm thấy Phòng trong Studio này"));
        if (!room.isActive()) {
            throw new ApiException(HttpStatus.CONFLICT, "ROOM_ARCHIVED",
                    Map.of("roomName", room.getName()),
                    "Phòng này đã được lưu trữ");
        }

        List<Session> daySessions = sessionRepo
                .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, day.getId());
        List<Booking> bookingRows = bookingRepo
                .findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookingRows) bookingsById.put(b.getId(), b);

        // Enforce single ON_AIR / REMIND in Room
        for (Session s : daySessions) {
            if (s.getRoomId().equals(roomId) && LIVE_IN_ROOM_STATUSES.contains(s.getStatus())) {
                throw new ApiException(HttpStatus.CONFLICT, "ROOM_BUSY",
                        Map.of("roomName", room.getName()),
                        "Phòng đang có ca chụp khác. Vui lòng hoàn tất ca hiện tại trước");
            }
        }

        Studio studio = studioRepo.findById(studioId).orElse(null);
        RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, room, bookingsById, daySessions, now);

        Session target;
        SessionEventAction action;
        if (requestedSessionId != null) {
            target = requireTodaySession(studioId, day.getId(), requestedSessionId);
            if (!target.getRoomId().equals(roomId)) {
                throw new ApiException(HttpStatus.CONFLICT, "SESSION_WRONG_ROOM",
                        "Ca chụp này không thuộc Phòng đã chọn");
            }
            if (target.getStatus() == SessionStatus.WAITING && target.getCalledAt() != null) {
                return buildSessionActionResponse(studioId, day, target, now, false);
            }
            if (target.getStatus() != SessionStatus.WAITING) {
                throw new ApiException(HttpStatus.CONFLICT, "INVALID_SESSION_STATUS",
                        Map.of("status", target.getStatus().name()),
                        "Chỉ có thể gọi ca chụp đang ở trạng thái Đang chờ");
            }
            if (eval.calledSession() != null && !eval.calledSession().getId().equals(target.getId())) {
                throw new ApiException(HttpStatus.CONFLICT, "ROOM_BUSY",
                        Map.of("roomName", room.getName()),
                        "Phòng đang gọi một lượt khác. Vui lòng xử lý lượt đang gọi trước");
            }
            Booking parent = bookingsById.get(target.getBookingId());
            if (parent == null || parent.getArrivedAt() == null) {
                throw new ApiException(HttpStatus.CONFLICT, "ARRIVAL_REQUIRED",
                        Map.of("bookingId", target.getBookingId()),
                        "Cần xác nhận khách đã đến trước khi gọi vào Phòng");
            }
            ensureBookingNotActiveOrCalledElsewhere(studioId, daySessions, target, bookingsById);

            boolean matchesRecommendation = eval.callDecision().sessionId() != null
                    && eval.callDecision().sessionId().equals(target.getId());
            if (!matchesRecommendation && !override) {
                throw new ApiException(HttpStatus.CONFLICT, "OVERRIDE_REQUIRED",
                        "Cần xác nhận ghi đè để gọi ca chụp ngoài thứ tự đề xuất");
            }
            action = matchesRecommendation && !override
                    ? SessionEventAction.CALL
                    : SessionEventAction.OVERRIDE_CALL;
        } else {
            if (eval.calledSession() != null) {
                return buildSessionActionResponse(studioId, day, eval.calledSession(), now, false);
            }
            CallDecision decision = eval.callDecision();
            if (decision.kind() == CallDecisionKind.HOLD_FOR_FIXED) {
                Map<String, Object> params = new LinkedHashMap<>();
                if (decision.ticketNumber() != null) params.put("ticketNumber", decision.ticketNumber());
                if (decision.bookingId() != null) params.put("bookingId", decision.bookingId());
                if (decision.sessionId() != null) params.put("sessionId", decision.sessionId());
                throw new ApiException(HttpStatus.CONFLICT, "HOLDING_FOR_FIXED", params,
                        "Phòng đang giữ chỗ cho khách đặt giờ cố định sắp tới");
            }
            if (decision.kind() == CallDecisionKind.FIXED_WINDOW_CLOSED) {
                Map<String, Object> params = new LinkedHashMap<>();
                if (decision.ticketNumber() != null) params.put("ticketNumber", decision.ticketNumber());
                if (decision.bookingId() != null) params.put("bookingId", decision.bookingId());
                if (decision.sessionId() != null) params.put("sessionId", decision.sessionId());
                throw new ApiException(HttpStatus.CONFLICT, "FIXED_WINDOW_CLOSED", params,
                        "Khách đặt giờ cố định đã quá giờ đến. Vui lòng chuyển sang Hàng chờ hoặc đánh dấu Không đến");
            }
            if (decision.kind() == CallDecisionKind.ROOM_OCCUPIED) {
                throw new ApiException(HttpStatus.CONFLICT, "ROOM_BUSY",
                        Map.of("roomName", room.getName()),
                        "Phòng đang có ca chụp khác");
            }
            if (decision.sessionId() == null) {
                throw new ApiException(HttpStatus.CONFLICT, "NO_ELIGIBLE_SESSION",
                        Map.of("roomName", room.getName()),
                        "Hiện chưa có khách đã đến sẵn sàng vào Phòng");
            }
            target = requireTodaySession(studioId, day.getId(), decision.sessionId());
            ensureBookingNotActiveOrCalledElsewhere(studioId, daySessions, target, bookingsById);
            action = SessionEventAction.CALL;
        }

        target.setCalledAt(now);
        sessionRepo.saveAndFlush(target);

        SessionEvent ev = recordEvent(
                studioId, day.getId(), target.getRoomId(), target.getBookingId(), target.getId(),
                action, actorAccountId,
                Map.of("previousCalledAt", ""), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        Map<String, Object> resp = buildSessionActionResponse(studioId, day, target, now, true);
        resp.put("eventId", ev.getId());
        return resp;
    }

    /**
     * Starts an eligible WAITING Session (WAITING -> ON_AIR).
     * Enforces Arrival, single ON_AIR/REMIND/called Session per Room, and single active/called Session per Booking.
     * Sessions explicitly called via R4/override bypass EARLIER_SESSION_WAITING.
     * Idempotent when already ON_AIR without churning revision.
     */
    @Transactional
    public Map<String, Object> startSession(long studioId, long sessionId) {
        return startSession(studioId, sessionId, null);
    }

    @Transactional
    public Map<String, Object> startSession(long studioId, long sessionId, Long actorAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        Session target = requireTodaySession(studioId, day.getId(), sessionId);
        if (target.getStatus() == SessionStatus.ON_AIR) {
            return buildSessionActionResponse(studioId, day, target, now, false);
        }
        if (target.getStatus() != SessionStatus.WAITING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_SESSION_STATUS",
                    Map.of("status", target.getStatus().name()),
                    "Ca chụp này không thể bắt đầu ở trạng thái hiện tại");
        }

        Booking parentBooking = bookingRepo.findByIdAndStudioId(target.getBookingId(), studioId).orElse(null);
        if (parentBooking == null || parentBooking.getArrivedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "ARRIVAL_REQUIRED",
                    Map.of("bookingId", target.getBookingId()),
                    "Cần xác nhận khách đã đến trước khi bắt đầu ca chụp");
        }

        List<Session> daySessions = sessionRepo.findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                studioId, day.getId());

        // 1) Single ON_AIR / REMIND or other called Session per Room
        for (Session s : daySessions) {
            if (s.getRoomId().equals(target.getRoomId())
                    && (LIVE_IN_ROOM_STATUSES.contains(s.getStatus())
                            || (s.getStatus() == SessionStatus.WAITING
                                    && s.getCalledAt() != null
                                    && !s.getId().equals(target.getId())))) {
                String roomName = resolveRoomName(studioId, target.getRoomId());
                throw new ApiException(HttpStatus.CONFLICT, "ROOM_BUSY",
                        Map.of("roomName", roomName),
                        "Phòng đang có ca chụp khác. Vui lòng hoàn tất ca hiện tại trước");
            }
        }

        // 2) Earliest unfinished arrived WAITING Session in the Room starts first unless target was explicitly Called
        if (target.getCalledAt() == null) {
            for (Session s : daySessions) {
                if (s.getRoomId().equals(target.getRoomId())
                        && s.getStatus() == SessionStatus.WAITING
                        && !s.getId().equals(target.getId())
                        && s.getScheduledStart().isBefore(target.getScheduledStart())) {
                    Booking earlierBooking = bookingRepo.findByIdAndStudioId(s.getBookingId(), studioId).orElse(null);
                    if (earlierBooking != null && earlierBooking.getArrivedAt() == null) {
                        continue;
                    }
                    Map<String, Object> params = new LinkedHashMap<>();
                    params.put("scheduledStart", HHMM.format(s.getScheduledStart()));
                    if (earlierBooking != null) {
                        params.put("ticketNumber", earlierBooking.getTicketNumber());
                        params.put("guestName", earlierBooking.getGuestName());
                    }
                    throw new ApiException(HttpStatus.CONFLICT, "EARLIER_SESSION_WAITING",
                            params,
                            "Phòng còn ca chụp sớm hơn đang chờ. Vui lòng mời ca sớm hơn vào trước hoặc hủy/đánh dấu không đến");
                }
            }
        }

        // 3) No concurrent ON_AIR / REMIND / called Session for the same Booking
        Map<Long, Booking> singleBookingMap = Map.of(parentBooking.getId(), parentBooking);
        ensureBookingNotActiveOrCalledElsewhere(studioId, daySessions, target, singleBookingMap);

        String previousCalledAt = target.getCalledAt() != null ? target.getCalledAt().toString() : "";
        target.setStatus(SessionStatus.ON_AIR);
        target.setStartedAt(now);
        target.setCalledAt(null);
        target.setFinishedAt(null);
        sessionRepo.saveAndFlush(target);
        syncQrLinkExpiration(day, target.getBookingId(), now);

        SessionEvent ev = recordEvent(
                studioId, day.getId(), target.getRoomId(), target.getBookingId(), target.getId(),
                SessionEventAction.START, actorAccountId,
                Map.of("previousCalledAt", previousCalledAt), now);

        recalculateLiveEstimatedStarts(studioId, day, Set.of(target.getRoomId()), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        Map<String, Object> resp = buildSessionActionResponse(studioId, day, target, now, true);
        resp.put("eventId", ev.getId());
        return resp;
    }

    /**
     * Finishes an ON_AIR or REMIND Session (-> DONE), optionally chaining R4 Call Next atomically.
     * Idempotent when already DONE without churning revision or altering finishedAt.
     */
    @Transactional
    public Map<String, Object> finishSession(long studioId, long sessionId) {
        return finishSession(studioId, sessionId, false, null);
    }

    @Transactional
    public Map<String, Object> finishSession(long studioId, long sessionId, boolean callNext, Long actorAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);

        Session target = requireTodaySession(studioId, day.getId(), sessionId);
        if (target.getStatus() == SessionStatus.DONE) {
            return buildSessionActionResponse(studioId, day, target, now, false);
        }
        if (!LIVE_IN_ROOM_STATUSES.contains(target.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_SESSION_STATUS",
                    Map.of("status", target.getStatus().name()),
                    "Chỉ có thể hoàn tất ca đang chụp hoặc sắp hết giờ");
        }

        SessionStatus previousStatus = target.getStatus();
        target.setStatus(SessionStatus.DONE);
        target.setFinishedAt(now);
        sessionRepo.saveAndFlush(target);
        roomReservations.releaseForSession(target.getId(), now);
        syncQrLinkExpiration(day, target.getBookingId(), now);

        Long chainedCalledSessionId = null;
        if (callNext) {
            Room room = roomRepo.findByIdAndStudioId(target.getRoomId(), studioId).orElse(null);
            if (room != null && room.isActive()) {
                Studio studio = studioRepo.findById(studioId).orElse(null);
                List<Session> daySessions = sessionRepo
                        .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, day.getId());
                Map<Long, Booking> bookingsById = new HashMap<>();
                for (Booking b : bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId())) {
                    bookingsById.put(b.getId(), b);
                }
                RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, room, bookingsById, daySessions, now);
                if (eval.calledSession() == null && eval.callDecision().sessionId() != null
                        && eval.callDecision().kind() == CallDecisionKind.CALL) {
                    Session next = sessionRepo.findByIdAndStudioId(eval.callDecision().sessionId(), studioId).orElse(null);
                    if (next != null && next.getStatus() == SessionStatus.WAITING && next.getCalledAt() == null) {
                        next.setCalledAt(now);
                        sessionRepo.saveAndFlush(next);
                        chainedCalledSessionId = next.getId();
                    }
                }
            }
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("previousStatus", previousStatus.name());
        if (chainedCalledSessionId != null) {
            payload.put("chainedCalledSessionId", chainedCalledSessionId);
        }
        SessionEvent ev = recordEvent(
                studioId, day.getId(), target.getRoomId(), target.getBookingId(), target.getId(),
                SessionEventAction.FINISH, actorAccountId, payload, now);

        recalculateLiveEstimatedStarts(studioId, day, Set.of(target.getRoomId()), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        Map<String, Object> resp = buildSessionActionResponse(studioId, day, target, now, true);
        resp.put("eventId", ev.getId());
        if (chainedCalledSessionId != null) {
            resp.put("calledNextSessionId", chainedCalledSessionId);
        }
        return resp;
    }

    /**
     * Handles Staff-triggered Missed Call on a currently called Session (R5):
     * - LIVE: 1st miss clears calledAt and moves back 2 places; 2nd miss marks NO_SHOW.
     * - FIXED_TIME: converts Booking to LIVE behind already-arrived Live Guests, preserving ticket # and QR Link.
     */
    @Transactional
    public Map<String, Object> missedCall(long studioId, long sessionId, Long actorAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        Session target = requireTodaySession(studioId, day.getId(), sessionId);
        if (target.getStatus() != SessionStatus.WAITING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_SESSION_STATUS",
                    Map.of("status", target.getStatus().name()),
                    "Chỉ có thể ghi nhận gọi nhỡ cho ca chụp đang ở trạng thái Đang chờ");
        }
        if (target.getCalledAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_NOT_CALLED",
                    "Ca chụp này hiện chưa được gọi");
        }

        Booking booking = bookingRepo.findByIdAndStudioId(target.getBookingId(), studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                        "Không tìm thấy Lượt đặt trong Studio này"));

        List<Session> daySessions = sessionRepo
                .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId())) {
            bookingsById.put(b.getId(), b);
        }

        String previousCalledAt = target.getCalledAt().toString();
        int previousMissedCalls = target.getMissedCalls();
        Integer previousQueuePosition = target.getQueuePosition();
        String previousScheduledStart = HHMM.format(target.getScheduledStart());

        SessionEvent ev;
        if (booking.getType() == BookingType.LIVE) {
            Map<String, Integer> previousPositions = snapshotLivePositions(target.getRoomId(), daySessions, bookingsById);
            int nextMiss = previousMissedCalls + 1;
            target.setMissedCalls(nextMiss);
            target.setCalledAt(null);
            if (nextMiss >= 2) {
                target.setStatus(SessionStatus.NO_SHOW);
                target.setFinishedAt(now);
                sessionRepo.saveAndFlush(target);
                roomReservations.releaseForSession(target.getId(), now);
                syncQrLinkExpiration(day, target.getBookingId(), now);
            } else {
                // Move back 2 places from target's current position among waiting LIVE sessions in this Room
                List<Session> allLive = daySessions.stream()
                        .filter(s -> s.getRoomId().equals(target.getRoomId())
                                && s.getStatus() == SessionStatus.WAITING
                                && bookingsById.get(s.getBookingId()) != null
                                && bookingsById.get(s.getBookingId()).getType() == BookingType.LIVE)
                        .sorted(Comparator
                                .comparingInt((Session s) -> s.getQueuePosition() == null ? Integer.MAX_VALUE : s.getQueuePosition())
                                .thenComparing(Session::getId))
                        .toList();
                int currentIdx = 0;
                List<Session> reordered = new ArrayList<>(allLive.size());
                for (int i = 0; i < allLive.size(); i++) {
                    if (allLive.get(i).getId().equals(target.getId())) {
                        currentIdx = i;
                    } else {
                        reordered.add(allLive.get(i));
                    }
                }
                int insertIdx = Math.min(currentIdx + 2, reordered.size());
                reordered.add(insertIdx, target);
                int pos = 1;
                for (Session s : reordered) {
                    s.setQueuePosition(pos++);
                    sessionRepo.save(s);
                }
                sessionRepo.flush();
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("previousCalledAt", previousCalledAt);
            payload.put("previousMissedCalls", previousMissedCalls);
            payload.put("previousQueuePosition", previousQueuePosition);
            payload.put("previousPositions", previousPositions);
            ev = recordEvent(
                    studioId, day.getId(), target.getRoomId(), target.getBookingId(), target.getId(),
                    SessionEventAction.MISSED_CALL, actorAccountId, payload, now);
        } else {
            // FIXED_TIME missed call -> convert Booking to LIVE behind already-arrived Live Guests
            List<Session> bookingWaiting = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(booking.getId()).stream()
                    .filter(s -> s.getStatus() == SessionStatus.WAITING)
                    .toList();
            Map<String, Object> payload = buildConvertToLiveSnapshot(bookingWaiting, daySessions, bookingsById);
            roomReservations.releaseForSessions(bookingWaiting.stream().map(Session::getId).toList(), now);
            booking.setType(BookingType.LIVE);
            bookingRepo.saveAndFlush(booking);

            Set<Long> touchedRooms = new HashSet<>();
            target.setCalledAt(null);
            target.setMissedCalls(previousMissedCalls + 1);
            placeBehindArrivedLive(target, daySessions, bookingsById);
            touchedRooms.add(target.getRoomId());
            for (Session otherWaiting : bookingWaiting) {
                if (!otherWaiting.getId().equals(target.getId())) {
                    otherWaiting.setCalledAt(null);
                    placeBehindArrivedLive(otherWaiting, daySessions, bookingsById);
                    touchedRooms.add(otherWaiting.getRoomId());
                }
            }

            ev = recordEvent(
                    studioId, day.getId(), target.getRoomId(), target.getBookingId(), target.getId(),
                    SessionEventAction.CONVERT_TO_LIVE, actorAccountId, payload, now);
            recalculateLiveEstimatedStarts(studioId, day, touchedRooms, now);

            day.bumpRevision();
            operatingDayRepo.saveAndFlush(day);

            Map<String, Object> resp = buildSessionActionResponse(studioId, day, target, now, true);
            resp.put("eventId", ev.getId());
            return resp;
        }

        recalculateLiveEstimatedStarts(studioId, day, Set.of(target.getRoomId()), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        Map<String, Object> resp = buildSessionActionResponse(studioId, day, target, now, true);
        resp.put("eventId", ev.getId());
        return resp;
    }

    /**
     * Converts a late FIXED_TIME Booking to LIVE, releasing all unstarted Fixed-Time reservations while
     * preserving ticket number and QR Link, and placing its waiting Sessions behind already-arrived Live Guests.
     */
    @Transactional
    public Map<String, Object> convertBookingToLive(long studioId, long bookingId, Long actorAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        Booking booking = bookingRepo.findByIdAndStudioId(bookingId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                        "Không tìm thấy Lượt đặt trong Studio này"));
        if (!booking.getOperatingDayId().equals(day.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_NOT_ACTIVE",
                    "Chỉ có thể chuyển đổi Lượt đặt trong Ngày hoạt động hôm nay");
        }
        if (booking.getType() == BookingType.LIVE) {
            return boardAck(studioId, day, false);
        }

        List<Session> bookingSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(booking.getId());
        List<Session> waitingSessions = bookingSessions.stream()
                .filter(s -> s.getStatus() == SessionStatus.WAITING)
                .toList();
        if (waitingSessions.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_NOT_ACTIVE",
                    "Lượt đặt này không còn ca chụp đang chờ để chuyển sang Hàng chờ trực tiếp");
        }

        List<Session> daySessions = sessionRepo
                .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId())) {
            bookingsById.put(b.getId(), b);
        }

        Session primary = waitingSessions.get(0);
        Map<String, Object> payload = buildConvertToLiveSnapshot(waitingSessions, daySessions, bookingsById);

        roomReservations.releaseForSessions(waitingSessions.stream().map(Session::getId).toList(), now);
        booking.setType(BookingType.LIVE);
        bookingRepo.saveAndFlush(booking);

        Set<Long> touchedRooms = new HashSet<>();
        for (Session ws : waitingSessions) {
            ws.setCalledAt(null);
            placeBehindArrivedLive(ws, daySessions, bookingsById);
            touchedRooms.add(ws.getRoomId());
        }

        SessionEvent ev = recordEvent(
                studioId, day.getId(), primary.getRoomId(), booking.getId(), primary.getId(),
                SessionEventAction.CONVERT_TO_LIVE, actorAccountId, payload, now);

        recalculateLiveEstimatedStarts(studioId, day, touchedRooms, now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        Map<String, Object> out = boardAck(studioId, day, true);
        out.put("eventId", ev.getId());
        return out;
    }

    /**
     * Reverses an undoable Staff action within 30 seconds if no later non-undone event in that Room/Booking depends on it.
     */
    @Transactional
    public Map<String, Object> undoSessionEvent(long studioId, long eventId, Long actorAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);

        SessionEvent event = sessionEventRepo.findByIdAndStudioId(eventId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND",
                        "Không tìm thấy thao tác để hoàn tác"));
        if (!event.getOperatingDayId().equals(day.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, "UNDO_EXPIRED",
                    "Chỉ có thể hoàn tác thao tác trong Ngày hoạt động hôm nay");
        }
        if (!UNDOABLE_ACTIONS.contains(event.getAction())) {
            throw new ApiException(HttpStatus.CONFLICT, "UNDO_BLOCKED",
                    "Thao tác này không hỗ trợ hoàn tác");
        }
        if (event.getUndoneAt() != null) {
            return boardAck(studioId, day, false);
        }
        if (now.isAfter(event.getCreatedAt().plus(UNDO_WINDOW))) {
            throw new ApiException(HttpStatus.CONFLICT, "UNDO_EXPIRED",
                    "Đã quá 30 giây nên không thể hoàn tác thao tác này");
        }

        // Refuse if any newer non-undone non-UNDO event occurred in the same Room or on the same Booking
        if (event.getRoomId() != null) {
            boolean blockedInRoom = sessionEventRepo
                    .findByStudioIdAndOperatingDayIdAndRoomIdAndIdGreaterThanAndUndoneAtIsNull(
                            studioId, day.getId(), event.getRoomId(), event.getId())
                    .stream()
                    .anyMatch(e -> e.getAction() != SessionEventAction.UNDO);
            if (blockedInRoom) {
                throw new ApiException(HttpStatus.CONFLICT, "UNDO_BLOCKED",
                        "Đã có thao tác mới hơn trong Phòng này nên không thể hoàn tác");
            }
        }
        if (event.getBookingId() != null) {
            boolean blockedOnBooking = sessionEventRepo
                    .findByStudioIdAndOperatingDayIdAndBookingIdAndIdGreaterThanAndUndoneAtIsNull(
                            studioId, day.getId(), event.getBookingId(), event.getId())
                    .stream()
                    .anyMatch(e -> e.getAction() != SessionEventAction.UNDO);
            if (blockedOnBooking) {
                throw new ApiException(HttpStatus.CONFLICT, "UNDO_BLOCKED",
                        "Đã có thao tác mới hơn trên Lượt đặt này nên không thể hoàn tác");
            }
        }

        JsonNode payload = parsePayload(event.getPayloadJson());
        switch (event.getAction()) {
            case ARRIVAL -> {
                Booking b = bookingRepo.findByIdAndStudioId(event.getBookingId(), studioId)
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                                "Không tìm thấy Lượt đặt"));
                String prev = payload.path("previousArrivedAt").asText("");
                b.setArrivedAt(prev.isBlank() ? null : Instant.parse(prev));
                bookingRepo.saveAndFlush(b);
            }
            case CALL, OVERRIDE_CALL -> {
                Session s = requireTodaySession(studioId, day.getId(), event.getSessionId());
                String prev = payload.path("previousCalledAt").asText("");
                s.setCalledAt(prev.isBlank() ? null : Instant.parse(prev));
                sessionRepo.saveAndFlush(s);
            }
            case START -> {
                Session s = requireTodaySession(studioId, day.getId(), event.getSessionId());
                String prevCalled = payload.path("previousCalledAt").asText("");
                s.setStatus(SessionStatus.WAITING);
                s.setStartedAt(null);
                s.setFinishedAt(null);
                s.setCalledAt(prevCalled.isBlank() ? null : Instant.parse(prevCalled));
                sessionRepo.saveAndFlush(s);
                syncQrLinkExpiration(day, s.getBookingId(), now);
            }
            case FINISH -> {
                Session s = requireTodaySession(studioId, day.getId(), event.getSessionId());
                String prevStatus = payload.path("previousStatus").asText(SessionStatus.ON_AIR.name());
                s.setStatus(SessionStatus.valueOf(prevStatus));
                s.setFinishedAt(null);
                sessionRepo.saveAndFlush(s);
                Booking parent = bookingRepo.findByIdAndStudioId(s.getBookingId(), studioId).orElse(null);
                if (parent != null && parent.getType() == BookingType.FIXED_TIME) {
                    roomRepo.findByIdAndStudioId(s.getRoomId(), studioId).ifPresent(room ->
                            roomReservations.reserveForSession(
                                    day, room, s.getId(), s.getScheduledStart(), s.getDurationMinutes(), now));
                }
                if (payload.has("chainedCalledSessionId") && payload.get("chainedCalledSessionId").canConvertToLong()) {
                    long chainedId = payload.get("chainedCalledSessionId").asLong();
                    sessionRepo.findByIdAndStudioId(chainedId, studioId).ifPresent(next -> {
                        if (next.getStatus() == SessionStatus.WAITING) {
                            next.setCalledAt(null);
                            sessionRepo.saveAndFlush(next);
                        }
                    });
                }
                syncQrLinkExpiration(day, s.getBookingId(), now);
            }
            case MISSED_CALL -> {
                Session s = requireTodaySession(studioId, day.getId(), event.getSessionId());
                String prevCalled = payload.path("previousCalledAt").asText("");
                s.setStatus(SessionStatus.WAITING);
                s.setFinishedAt(null);
                s.setCalledAt(prevCalled.isBlank() ? null : Instant.parse(prevCalled));
                s.setMissedCalls(payload.path("previousMissedCalls").asInt(0));
                if (payload.has("previousQueuePosition") && payload.get("previousQueuePosition").isInt()) {
                    s.setQueuePosition(payload.get("previousQueuePosition").asInt());
                }
                sessionRepo.saveAndFlush(s);
                restoreLivePositions(studioId, payload.path("previousPositions"));
                syncQrLinkExpiration(day, s.getBookingId(), now);
            }
            case CONVERT_TO_LIVE -> {
                Booking b = bookingRepo.findByIdAndStudioId(event.getBookingId(), studioId)
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                                "Không tìm thấy Lượt đặt"));
                b.setType(BookingType.FIXED_TIME);
                bookingRepo.saveAndFlush(b);
                JsonNode affected = payload.path("sessions");
                if (affected.isArray() && !affected.isEmpty()) {
                    for (JsonNode item : affected) {
                        long sid = item.path("sessionId").asLong();
                        Session s = requireTodaySession(studioId, day.getId(), sid);
                        String prevCalled = item.path("previousCalledAt").asText("");
                        s.setCalledAt(prevCalled.isBlank() ? null : Instant.parse(prevCalled));
                        s.setMissedCalls(item.path("previousMissedCalls").asInt(0));
                        s.setQueuePosition(item.has("previousQueuePosition") && item.get("previousQueuePosition").isInt()
                                ? item.get("previousQueuePosition").asInt()
                                : null);
                        String prevStart = item.path("previousScheduledStart").asText("");
                        if (!prevStart.isBlank()) {
                            s.setScheduledStart(BookingPlacement.parseStart(prevStart));
                        }
                        sessionRepo.saveAndFlush(s);
                        roomRepo.findByIdAndStudioId(s.getRoomId(), studioId).ifPresent(room ->
                                roomReservations.reserveForSession(
                                        day, room, s.getId(), s.getScheduledStart(), s.getDurationMinutes(), now));
                    }
                    JsonNode positionsByRoom = payload.path("previousPositionsByRoom");
                    if (positionsByRoom.isObject()) {
                        positionsByRoom.fields().forEachRemaining(e -> restoreLivePositions(studioId, e.getValue()));
                    }
                } else {
                    Session s = requireTodaySession(studioId, day.getId(), event.getSessionId());
                    String prevCalled = payload.path("previousCalledAt").asText("");
                    s.setCalledAt(prevCalled.isBlank() ? null : Instant.parse(prevCalled));
                    s.setMissedCalls(payload.path("previousMissedCalls").asInt(0));
                    s.setQueuePosition(payload.has("previousQueuePosition") && payload.get("previousQueuePosition").isInt()
                            ? payload.get("previousQueuePosition").asInt()
                            : null);
                    String prevStart = payload.path("previousScheduledStart").asText("");
                    if (!prevStart.isBlank()) {
                        s.setScheduledStart(BookingPlacement.parseStart(prevStart));
                    }
                    sessionRepo.saveAndFlush(s);
                    roomRepo.findByIdAndStudioId(s.getRoomId(), studioId).ifPresent(room ->
                            roomReservations.reserveForSession(
                                    day, room, s.getId(), s.getScheduledStart(), s.getDurationMinutes(), now));
                    restoreLivePositions(studioId, payload.path("previousPositions"));
                }
            }
            default -> throw new ApiException(HttpStatus.CONFLICT, "UNDO_BLOCKED",
                    "Thao tác này không hỗ trợ hoàn tác");
        }

        event.setUndoneAt(now);
        sessionEventRepo.saveAndFlush(event);
        recordEvent(
                studioId, day.getId(), event.getRoomId(), event.getBookingId(), event.getSessionId(),
                SessionEventAction.UNDO, actorAccountId,
                Map.of("undoneEventId", event.getId(), "undoneAction", event.getAction().name()), now);

        if (event.getRoomId() != null) {
            recalculateLiveEstimatedStarts(studioId, day, Set.of(event.getRoomId()), now);
        }

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return boardAck(studioId, day, true);
    }

    /**
     * Cancels a WAITING Session (WAITING -> CANCELED), immediately freeing its slot and unblocking later Sessions.
     * Idempotent when already CANCELED without churning revision.
     */
    @Transactional
    public Map<String, Object> cancelSession(long studioId, long sessionId) {
        return transitionWaitingToTerminal(studioId, sessionId, SessionStatus.CANCELED,
                "Chỉ có thể hủy ca chụp đang ở trạng thái Đang chờ");
    }

    /**
     * Marks a WAITING Session as NO_SHOW (WAITING -> NO_SHOW), immediately freeing its slot and unblocking later Sessions.
     * Idempotent when already NO_SHOW without churning revision.
     */
    @Transactional
    public Map<String, Object> noShowSession(long studioId, long sessionId) {
        return transitionWaitingToTerminal(studioId, sessionId, SessionStatus.NO_SHOW,
                "Chỉ có thể đánh dấu Không đến cho ca chụp đang ở trạng thái Đang chờ");
    }

    private Map<String, Object> transitionWaitingToTerminal(
            long studioId, long sessionId, SessionStatus terminalStatus, String invalidStatusMessage) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);

        Session target = requireTodaySession(studioId, day.getId(), sessionId);
        if (target.getStatus() == terminalStatus) {
            return buildSessionActionResponse(studioId, day, target, now, false);
        }
        if (target.getStatus() != SessionStatus.WAITING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_SESSION_STATUS",
                    Map.of("status", target.getStatus().name()),
                    invalidStatusMessage);
        }

        target.setStatus(terminalStatus);
        target.setCalledAt(null);
        target.setFinishedAt(now);
        sessionRepo.saveAndFlush(target);
        roomReservations.releaseForSession(target.getId(), now);
        syncQrLinkExpiration(day, target.getBookingId(), now);
        recalculateLiveEstimatedStarts(studioId, day, Set.of(target.getRoomId()), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return buildSessionActionResponse(studioId, day, target, now, true);
    }

    /**
     * Moves a WAITING Session to any minute or active Room within today's Operating Hours.
     * - Staff may move freely to conflict-free slots.
     * - OWNER_ADMIN / CO_ADMIN may pass override=true to bypass Room overlap ONLY, while STILL strictly
     *   enforcing [openTime, closeTime], active studio-owned Room, and same-Booking non-overlap.
     * Idempotent no-op when target Room and scheduledStart match current values (does not churn revision).
     */
    @Transactional
    public Map<String, Object> moveSession(
            long studioId,
            long sessionId,
            Long requestedRoomId,
            String scheduledStartRaw,
            boolean override,
            boolean callerIsAdmin) {
        if (override && !callerIsAdmin) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Chỉ Chủ quản trị hoặc Đồng quản trị mới có quyền ghi đè giờ chụp");
        }

        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        Session target = requireTodaySession(studioId, day.getId(), sessionId);
        if (target.getStatus() != SessionStatus.WAITING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_SESSION_STATUS",
                    Map.of("status", target.getStatus().name()),
                    "Chỉ có thể đổi giờ hoặc đổi Phòng cho ca chụp đang ở trạng thái Đang chờ");
        }

        long targetRoomId = requestedRoomId != null ? requestedRoomId : target.getRoomId();
        Room targetRoom = roomRepo.findByIdAndStudioId(targetRoomId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND",
                        "Không tìm thấy Phòng trong Studio này"));
        if (!targetRoom.isActive()) {
            throw new ApiException(HttpStatus.CONFLICT, "ROOM_ARCHIVED",
                    Map.of("roomName", targetRoom.getName()),
                    "Phòng này đã được lưu trữ và không thể nhận ca chụp mới");
        }

        LocalTime newStart = scheduledStartRaw != null
                ? BookingPlacement.parseStart(scheduledStartRaw)
                : target.getScheduledStart();
        int newStartMin = toMinutes(newStart);
        int newEndMin = newStartMin + target.getDurationMinutes();

        BookingPlacement.requireWithinHours(day, newStartMin, newEndMin);

        // Idempotent no-op if nothing actually changes
        if (targetRoom.getId().equals(target.getRoomId()) && newStart.equals(target.getScheduledStart())) {
            return buildSessionActionResponse(studioId, day, target, now, false);
        }

        List<Session> activeSessions = sessionRepo.findByStudioIdAndOperatingDayIdAndStatusIn(
                studioId, day.getId(), SessionStatus.ACTIVE_STATUSES);

        // 1) Same-Booking non-overlap (strictly enforced EVEN with Admin override!)
        for (Session existing : activeSessions) {
            if (existing.getId().equals(target.getId())) continue;
            if (!existing.getBookingId().equals(target.getBookingId())) continue;
            int exStart = toMinutes(existing.getScheduledStart());
            int exEnd = exStart + existing.getDurationMinutes();
            if (newStartMin < exEnd && exStart < newEndMin) {
                throw new ApiException(HttpStatus.CONFLICT, "BOOKING_OVERLAP",
                        "Các ca chụp trong cùng một Lượt đặt không thể chồng chéo thời gian");
            }
        }

        // 2) Room overlap check (bypassed ONLY when Admin sets override=true)
        boolean roomOverlap = false;
        for (Session existing : activeSessions) {
            if (existing.getId().equals(target.getId())) continue;
            if (!existing.getRoomId().equals(targetRoom.getId())) continue;
            int exStart = toMinutes(existing.getScheduledStart());
            int exEnd = exStart + existing.getDurationMinutes();
            if (newStartMin < exEnd && exStart < newEndMin) {
                roomOverlap = true;
                break;
            }
        }

        if (roomOverlap && !override) {
            throw BookingPlacement.slotConflict(targetRoom, newStart);
        }

        placement.requireNotHeld(day, targetRoom, newStart, target.getDurationMinutes(), null, now);

        if (!targetRoom.getId().equals(target.getRoomId())) {
            // Themes belong to a Room, so the choice cannot follow the Session into another one.
            target.setThemeId(null);
            target.setThemeName(null);
        }
        long previousRoomId = target.getRoomId();
        target.setRoomId(targetRoom.getId());
        target.setScheduledStart(newStart);
        target.setOverrideUsed(override && roomOverlap);
        sessionRepo.saveAndFlush(target);

        Booking parentBooking = bookingRepo.findByIdAndStudioId(target.getBookingId(), studioId).orElse(null);
        if (parentBooking != null && parentBooking.getType() == BookingType.FIXED_TIME) {
            // Admin override=true bypasses Room overlap (including changeover buffer overlaps)
            roomReservations.replaceSessionReservation(
                    day, targetRoom, target.getId(), newStart, target.getDurationMinutes(),
                    override, now);
        }
        recalculateLiveEstimatedStarts(studioId, day, Set.of(previousRoomId, targetRoom.getId()), now);

        // Keep chronological sequenceOrder accurate across chained Booking sessions
        List<Session> bookingSessions = new ArrayList<>(
                sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(target.getBookingId()));
        if (bookingSessions.size() > 1) {
            bookingSessions.sort(Comparator.comparing(Session::getScheduledStart).thenComparing(Session::getId));
            int seq = 1;
            for (Session bs : bookingSessions) {
                if (bs.getSequenceOrder() != seq) {
                    bs.setSequenceOrder(seq);
                    sessionRepo.save(bs);
                }
                seq++;
            }
            sessionRepo.flush();
        }
        syncQrLinkExpiration(day, target.getBookingId(), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return buildSessionActionResponse(studioId, day, target, now, true);
    }

    /**
     * Updates guestName and/or staffNote on an active Booking belonging to today's Operating Day.
     * Idempotent when values are unchanged without churning revision.
     */
    @Transactional
    public Map<String, Object> updateBooking(
            long studioId,
            long bookingId,
            boolean hasGuestName,
            String guestNameRaw,
            boolean hasStaffNote,
            String staffNoteRaw) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        Booking booking = bookingRepo.findByIdAndStudioId(bookingId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                        "Không tìm thấy Lượt đặt trong Studio này"));

        if (!booking.getOperatingDayId().equals(day.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_NOT_ACTIVE",
                    "Chỉ có thể chỉnh sửa Lượt đặt đang hoạt động trong hôm nay");
        }

        List<Session> bookingSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(booking.getId());
        boolean hasActiveSession = bookingSessions.stream().anyMatch(s -> s.getStatus().isActive());
        if (!hasActiveSession) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_NOT_ACTIVE",
                    "Lượt đặt này đã kết thúc và không thể chỉnh sửa");
        }

        String nextName = hasGuestName ? sanitizeGuestName(guestNameRaw) : booking.getGuestName();
        String nextNote = hasStaffNote ? sanitizeText(staffNoteRaw, 500) : booking.getStaffNote();

        boolean changed = !nextName.equals(booking.getGuestName()) || !nextNote.equals(booking.getStaffNote());
        if (changed) {
            booking.setGuestName(nextName);
            booking.setStaffNote(nextNote);
            bookingRepo.saveAndFlush(booking);

            day.bumpRevision();
            operatingDayRepo.saveAndFlush(day);
        }

        List<Long> sessionIds = bookingSessions.stream().map(Session::getId).toList();
        OverrunResult bookingOverruns = computeOverruns(day, bookingSessions, now);
        Map<String, Object> board = buildBoardPayload(studioId, day, now);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("changed", changed);
        out.put("booking", toBookingView(booking, sessionIds, bookingOverruns.bookingIds().contains(booking.getId())));
        out.put("board", board);
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
        return out;
    }

    /**
     * Sweeps any ON_AIR Sessions whose server-timestamped duration has elapsed into REMIND for the given OperatingDay.
     */
    @Transactional
    public OperatingDay sweepExpiredOnAirSessions(long studioId, OperatingDay day, Instant now) {
        return sweepExpiredOnAirSessions(studioId, day, now, false);
    }

    private void syncQrLinkExpiration(OperatingDay day, long bookingId, Instant now) {
        qrLinkRepo.findByBookingIdAndStudioId(bookingId, day.getStudioId()).ifPresent(qrLink -> {
            List<Session> bookingSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(bookingId);
            Instant recalculated = QrLinkExpirationCalculator.computeExpiresAt(day, bookingSessions, now);
            if (!recalculated.equals(qrLink.getExpiresAt())) {
                qrLink.setExpiresAt(recalculated);
                qrLinkRepo.saveAndFlush(qrLink);
            }
        });
    }

    private OperatingDay sweepExpiredOnAirSessions(long studioId, OperatingDay day, Instant now, boolean alreadyLocked) {
        List<Session> onAir = sessionRepo.findByStudioIdAndOperatingDayIdAndStatusIn(
                studioId, day.getId(), List.of(SessionStatus.ON_AIR));
        boolean anyExpired = false;
        for (Session s : onAir) {
            if (isOnAirExpired(s, now)) {
                anyExpired = true;
                break;
            }
        }
        if (!anyExpired) return day;

        OperatingDay lockedDay = alreadyLocked ? day : operatingDays.lockFresh(day);
        List<Session> freshOnAir = alreadyLocked
                ? onAir
                : sessionRepo.findByStudioIdAndOperatingDayIdAndStatusIn(
                        studioId, lockedDay.getId(), List.of(SessionStatus.ON_AIR));

        boolean mutated = false;
        for (Session s : freshOnAir) {
            if (isOnAirExpired(s, now)) {
                s.setStatus(SessionStatus.REMIND);
                sessionRepo.save(s);
                mutated = true;
            }
        }
        if (mutated) {
            sessionRepo.flush();
            lockedDay.bumpRevision();
            operatingDayRepo.saveAndFlush(lockedDay);
        }
        return lockedDay;
    }

    private static boolean isOnAirExpired(Session s, Instant now) {
        if (s.getStatus() != SessionStatus.ON_AIR || s.getStartedAt() == null) return false;
        Instant expiresAt = s.getStartedAt().plus(Duration.ofMinutes(s.getDurationMinutes()));
        return !now.isBefore(expiresAt);
    }

    private Session requireTodaySession(long studioId, long operatingDayId, long sessionId) {
        Session session = sessionRepo.findByIdAndStudioId(sessionId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND",
                        "Không tìm thấy ca chụp trong Studio này"));
        if (!session.getOperatingDayId().equals(operatingDayId)) {
            throw new ApiException(HttpStatus.CONFLICT, "SESSION_NOT_TODAY",
                    "Chỉ có thể thao tác trên các ca chụp của Ngày hoạt động hôm nay");
        }
        return session;
    }

    private String resolveRoomName(long studioId, long roomId) {
        return roomRepo.findByIdAndStudioId(roomId, studioId).map(Room::getName).orElse("");
    }

    private Map<String, Object> buildSessionActionResponse(
            long studioId, OperatingDay day, Session target, Instant now, boolean changed) {
        Booking parent = bookingRepo.findByIdAndStudioId(target.getBookingId(), studioId).orElse(null);
        List<Session> bookingSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(target.getBookingId());
        List<Long> sessionIds = bookingSessions.stream().map(Session::getId).toList();
        String roomName = resolveRoomName(studioId, target.getRoomId());
        OverrunResult bookingOverruns = computeOverruns(day, bookingSessions, now);

        Map<String, Object> board = buildBoardPayload(studioId, day, now);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("changed", changed);
        out.put("session", toSessionView(target, parent, roomName, bookingOverruns.sessionIds().contains(target.getId())));
        if (parent != null) {
            out.put("booking", toBookingView(parent, sessionIds, bookingOverruns.bookingIds().contains(parent.getId())));
        }
        out.put("board", board);
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
        return out;
    }

    private OverrunResult computeOverruns(OperatingDay day, List<Session> sessionRows, Instant now) {
        Map<Long, List<Session>> byBooking = new HashMap<>();
        for (Session s : sessionRows) {
            byBooking.computeIfAbsent(s.getBookingId(), k -> new ArrayList<>()).add(s);
        }
        Set<Long> overrunBookings = new HashSet<>();
        Set<Long> overrunSessions = new HashSet<>();
        for (Map.Entry<Long, List<Session>> entry : byBooking.entrySet()) {
            List<Session> list = entry.getValue();
            if (list.size() < 2) continue;
            for (Session early : list) {
                if (!LIVE_IN_ROOM_STATUSES.contains(early.getStatus())) continue;
                for (Session late : list) {
                    if (late.getId().equals(early.getId())) continue;
                    if (late.getStatus() != SessionStatus.WAITING) continue;
                    boolean isEarlier = early.getSequenceOrder() < late.getSequenceOrder()
                            || early.getScheduledStart().isBefore(late.getScheduledStart());
                    if (!isEarlier) continue;
                    Instant lateStart = ZonedDateTime.of(
                            day.getDayDate(), late.getScheduledStart(), ClockConfig.STUDIO_ZONE).toInstant();
                    if (!now.isBefore(lateStart)) {
                        overrunBookings.add(entry.getKey());
                        overrunSessions.add(early.getId());
                        overrunSessions.add(late.getId());
                    }
                }
            }
        }
        return new OverrunResult(overrunBookings, overrunSessions);
    }

    private List<Map<String, Object>> computeNextGuestReminders(
            List<Room> activeRooms,
            Map<Long, Booking> bookingsById,
            List<Session> sessionRows,
            Instant now) {
        Set<Long> liveBookings = new HashSet<>();
        Map<Long, List<Session>> byRoom = new HashMap<>();
        for (Session s : sessionRows) {
            byRoom.computeIfAbsent(s.getRoomId(), k -> new ArrayList<>()).add(s);
            if (LIVE_IN_ROOM_STATUSES.contains(s.getStatus())) {
                liveBookings.add(s.getBookingId());
            }
        }

        List<Map<String, Object>> reminders = new ArrayList<>();
        for (Room room : activeRooms) {
            List<Session> roomSessions = byRoom.getOrDefault(room.getId(), List.of());
            boolean roomBusy = roomSessions.stream().anyMatch(s -> LIVE_IN_ROOM_STATUSES.contains(s.getStatus()));
            if (roomBusy) continue;

            Session latestDone = roomSessions.stream()
                    .filter(s -> s.getStatus() == SessionStatus.DONE && s.getFinishedAt() != null)
                    .max(Comparator.comparing(Session::getFinishedAt).thenComparing(Session::getId))
                    .orElse(null);
            if (latestDone == null) continue;

            Duration idle = Duration.between(latestDone.getFinishedAt(), now);
            if (idle.compareTo(NEXT_GUEST_REMINDER_DELAY) < 0) continue;

            Session nextWaiting = roomSessions.stream()
                    .filter(s -> s.getStatus() == SessionStatus.WAITING)
                    .min(Comparator.comparing(Session::getScheduledStart)
                            .thenComparingInt(Session::getSequenceOrder)
                            .thenComparing(Session::getId))
                    .orElse(null);
            if (nextWaiting == null) continue;

            // Only remind if the earliest waiting guest is eligible to enter (not shooting in another Room)
            if (liveBookings.contains(nextWaiting.getBookingId())) continue;

            Booking nextBooking = bookingsById.get(nextWaiting.getBookingId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("roomId", room.getId());
            item.put("roomName", room.getName());
            item.put("lastFinishedSessionId", latestDone.getId());
            item.put("lastFinishedAt", latestDone.getFinishedAt().toString());
            item.put("idleMinutes", idle.toMinutes());
            item.put("nextSessionId", nextWaiting.getId());
            item.put("nextBookingId", nextWaiting.getBookingId());
            item.put("nextTicketNumber", nextBooking != null ? nextBooking.getTicketNumber() : null);
            item.put("nextGuestName", nextBooking != null ? nextBooking.getGuestName() : "");
            item.put("nextScheduledStart", HHMM.format(nextWaiting.getScheduledStart()));
            reminders.add(item);
        }
        return reminders;
    }

    /**
     * Atomically creates one Booking with 1..N Sessions (same-room multi-round or multi-room chained),
     * locking the Operating Day row with PESSIMISTIC_WRITE.
     * Counter Bookings are marked arrived immediately (arrivedAt = now).
     */
    @Transactional
    public Map<String, Object> createBooking(
            long studioId,
            long createdById,
            String guestNameRaw,
            String staffNoteRaw,
            List<SegmentInput> rawSegments) {
        return createBooking(studioId, createdById, guestNameRaw, staffNoteRaw, BookingType.FIXED_TIME, rawSegments);
    }

    @Transactional
    public Map<String, Object> createBooking(
            long studioId,
            long createdById,
            String guestNameRaw,
            String staffNoteRaw,
            BookingType bookingType,
            List<SegmentInput> rawSegments) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);
        BookingType type = bookingType == null ? BookingType.FIXED_TIME : bookingType;
        List<Segment> plan = placement.plan(day, rawSegments, type, null, now);

        if (type == BookingType.LIVE) {
            Studio studio = studioRepo.findById(studioId).orElse(null);
            List<Session> daySessions = sessionRepo
                    .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, day.getId());
            Map<Long, Booking> bookingsById = new HashMap<>();
            for (Booking b : bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId())) {
                bookingsById.put(b.getId(), b);
            }
            for (Segment seg : plan) {
                RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, seg.room(), bookingsById, daySessions, now);
                if (!RoomScheduler.acceptsLiveBooking(
                        eval.safeTimeline().liveQueueEndMinute(),
                        RoomQueueBridge.toMinutes(day.getCloseTime()),
                        seg.durationMinutes(),
                        seg.room().getChangeoverMinutes())) {
                    throw new ApiException(HttpStatus.CONFLICT, "LIVE_QUEUE_CLOSED",
                            Map.of("roomName", seg.room().getName()),
                            "Hàng chờ trực tiếp cho Phòng này đã đóng trước giờ đóng cửa");
                }
            }
        }

        Booking booking = new Booking();
        booking.setGuestName(sanitizeGuestName(guestNameRaw));
        booking.setStaffNote(sanitizeText(staffNoteRaw, 500));
        booking.setCreatedById(createdById);
        booking.setSource(BookingSource.STAFF);
        booking.setType(type);
        booking.setArrivedAt(now);
        List<Session> createdSessions = placement.commit(day, booking, plan, now);
        if (type == BookingType.LIVE) {
            Set<Long> touchedRooms = new HashSet<>();
            for (Session s : createdSessions) touchedRooms.add(s.getRoomId());
            recalculateLiveEstimatedStarts(studioId, day, touchedRooms, now);
        }
        Map<Long, String> roomNames = BookingPlacement.roomNames(plan);

        List<Long> sessionIds = new ArrayList<>(createdSessions.size());
        List<Map<String, Object>> sessionViews = new ArrayList<>(createdSessions.size());
        for (Session s : createdSessions) {
            sessionIds.add(s.getId());
            sessionViews.add(toSessionView(s, booking, roomNames.getOrDefault(s.getRoomId(), "")));
        }

        Map<String, Object> board = buildBoardPayload(studioId, day, now);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("booking", toBookingView(booking, sessionIds));
        out.put("sessions", sessionViews);
        out.put("board", board);
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
        return out;
    }

    /** Staff confirm that the Guest's bank transfer arrived (TO_VERIFY -> PAID). Idempotent. */
    @Transactional
    public Map<String, Object> verifyPayment(long studioId, long bookingId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Booking booking = bookingRepo.findByIdAndStudioId(bookingId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                        "Không tìm thấy Lượt đặt trong Studio này"));
        if (booking.getPaymentStatus() == PaymentStatus.NOT_REQUIRED) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_NOT_REQUIRED",
                    "Lượt đặt này không cần thanh toán trực tuyến");
        }
        boolean changed = booking.getPaymentStatus() == PaymentStatus.TO_VERIFY;
        if (changed) {
            booking.setPaymentStatus(PaymentStatus.PAID);
            bookingRepo.saveAndFlush(booking);
            day.bumpRevision();
            operatingDayRepo.saveAndFlush(day);
        }
        return boardAck(studioId, day, changed);
    }

    /** Marks online Bookings as noticed, clearing the notification for everyone in the Studio. Idempotent. */
    @Transactional
    public Map<String, Object> markOnlineBookingsSeen(long studioId, Set<Long> bookingIds) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        boolean changed = false;
        for (Booking b : bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId())) {
            if (b.getSource() == BookingSource.BOOKING_LINK && b.getSeenAt() == null && bookingIds.contains(b.getId())) {
                b.setSeenAt(now);
                bookingRepo.save(b);
                changed = true;
            }
        }
        if (changed) {
            bookingRepo.flush();
            day.bumpRevision();
            operatingDayRepo.saveAndFlush(day);
        }
        return boardAck(studioId, day, changed);
    }

    private Map<String, Object> boardAck(long studioId, OperatingDay day, boolean changed) {
        Instant now = Instant.now(clock);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("changed", changed);
        out.put("board", buildBoardPayload(studioId, day, now));
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
        return out;
    }

    public Map<String, Object> buildBoardPayload(long studioId, OperatingDay day, Instant now) {
        Map<Long, List<Map<String, Object>>> themesByRoom = roomThemes.viewsByRoom(studioId);
        List<Room> allRooms = roomRepo.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
        Map<Long, String> roomNames = new HashMap<>();
        List<Room> activeRooms = new ArrayList<>();
        List<Map<String, Object>> activeRoomViews = new ArrayList<>();
        for (Room r : allRooms) {
            roomNames.put(r.getId(), r.getName());
            if (r.isActive()) {
                activeRooms.add(r);
                activeRoomViews.add(RoomService.toView(r, themesByRoom.getOrDefault(r.getId(), List.of())));
            }
        }

        List<Booking> bookingRows = bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(
                studioId, day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        Map<Long, List<Long>> sessionIdsByBooking = new HashMap<>();
        for (Booking b : bookingRows) {
            bookingsById.put(b.getId(), b);
            sessionIdsByBooking.put(b.getId(), new ArrayList<>());
        }

        List<Session> sessionRows = sessionRepo.findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                studioId, day.getId());
        // Group session IDs in sequenceOrder per booking
        List<Session> bySeq = new ArrayList<>(sessionRows);
        bySeq.sort(Comparator.comparingInt(Session::getSequenceOrder).thenComparing(Session::getId));
        for (Session s : bySeq) {
            List<Long> ids = sessionIdsByBooking.get(s.getBookingId());
            if (ids != null) ids.add(s.getId());
        }

        Studio studio = studioRepo.findById(studioId).orElse(null);
        int arrivalWindowMinutes = studio != null ? studio.getArrivalWindowMinutes() : 5;
        int callTimeoutMinutes = studio != null ? studio.getCallTimeoutMinutes() : 3;
        int nowMin = RoomQueueBridge.toDayMinute(day, now);

        OverrunResult overruns = computeOverruns(day, sessionRows, now);
        List<Map<String, Object>> reminders = computeNextGuestReminders(activeRooms, bookingsById, sessionRows, now);
        List<Map<String, Object>> roomQueueStates = buildRoomQueueViews(
                studio, day, activeRooms, bookingsById, sessionRows, now);
        Map<String, Object> latestUndo = findLatestUndoableEvent(studioId, day.getId(), bookingsById, now);

        List<Map<String, Object>> bookingViews = new ArrayList<>(bookingRows.size());
        for (Booking b : bookingRows) {
            bookingViews.add(toBookingView(
                    b,
                    sessionIdsByBooking.getOrDefault(b.getId(), List.of()),
                    overruns.bookingIds().contains(b.getId())));
        }

        List<Map<String, Object>> sessionViews = new ArrayList<>(sessionRows.size());
        for (Session s : sessionRows) {
            Booking parent = bookingsById.get(s.getBookingId());
            boolean arrivalExpired = parent != null
                    && parent.getType() == BookingType.FIXED_TIME
                    && parent.getArrivedAt() == null
                    && s.getStatus() == SessionStatus.WAITING
                    && nowMin >= toMinutes(s.getScheduledStart()) + arrivalWindowMinutes;
            boolean callTimedOut = s.getStatus() == SessionStatus.WAITING
                    && s.getCalledAt() != null
                    && !now.isBefore(s.getCalledAt().plus(Duration.ofMinutes(callTimeoutMinutes)));
            sessionViews.add(toSessionView(
                    s,
                    parent,
                    roomNames.getOrDefault(s.getRoomId(), ""),
                    overruns.sessionIds().contains(s.getId()),
                    arrivalExpired,
                    callTimedOut));
        }

        List<Map<String, Object>> pendingCheckouts = checkoutRepo
                .findPendingVerification(studioId, day.getId(), now).stream()
                .map(c -> GuestBookingService.toPendingCheckoutView(c, roomNames.getOrDefault(c.getRoomId(), "")))
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("unchanged", false);
        out.put("operatingDay", operatingDays.toView(day));
        out.put("rooms", activeRoomViews);
        out.put("bookings", bookingViews);
        out.put("sessions", sessionViews);
        out.put("roomQueueStates", roomQueueStates);
        out.put("latestUndoableEvent", latestUndo);
        out.put("pendingCheckouts", pendingCheckouts);
        out.put("holds", checkoutRepo.findHolding(studioId, day.getId(), now).stream()
                .map(QueueBoardService::toHoldView).toList());
        out.put("nextGuestReminders", reminders);
        out.put("overrunBookingIds", overruns.bookingIds().stream().sorted().toList());
        out.put("overrunSessionIds", overruns.sessionIds().stream().sorted().toList());
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
        return out;
    }

    private void ensureBookingNotActiveOrCalledElsewhere(
            long studioId, List<Session> daySessions, Session target, Map<Long, Booking> bookingsById) {
        for (Session s : daySessions) {
            if (s.getBookingId().equals(target.getBookingId())
                    && !s.getId().equals(target.getId())
                    && (LIVE_IN_ROOM_STATUSES.contains(s.getStatus())
                            || (s.getStatus() == SessionStatus.WAITING && s.getCalledAt() != null))) {
                String busyRoomName = resolveRoomName(studioId, s.getRoomId());
                Booking parent = bookingsById.get(target.getBookingId());
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("roomName", busyRoomName);
                if (parent != null) params.put("ticketNumber", parent.getTicketNumber());
                throw new ApiException(HttpStatus.CONFLICT, "BOOKING_ALREADY_ON_AIR",
                        params,
                        "Lượt đặt này đang chụp hoặc đang được gọi ở một Phòng khác");
            }
        }
    }

    private SessionEvent recordEvent(
            long studioId,
            long operatingDayId,
            Long roomId,
            Long bookingId,
            Long sessionId,
            SessionEventAction action,
            Long actorAccountId,
            Map<String, Object> payload,
            Instant now) {
        SessionEvent ev = new SessionEvent();
        ev.setStudioId(studioId);
        ev.setOperatingDayId(operatingDayId);
        ev.setRoomId(roomId);
        ev.setBookingId(bookingId);
        ev.setSessionId(sessionId);
        ev.setAction(action);
        ev.setActorAccountId(actorAccountId);
        ev.setPayloadJson(writePayload(payload));
        ev.setCreatedAt(now);
        return sessionEventRepo.saveAndFlush(ev);
    }

    private String writePayload(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (Exception e) {
            return "{}";
        }
    }

    private JsonNode parsePayload(String json) {
        try {
            return json == null || json.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(json);
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    private static Map<String, Integer> snapshotLivePositions(
            long roomId, List<Session> daySessions, Map<Long, Booking> bookingsById) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (Session s : daySessions) {
            Booking b = bookingsById.get(s.getBookingId());
            if (s.getRoomId().equals(roomId)
                    && s.getStatus() == SessionStatus.WAITING
                    && b != null
                    && b.getType() == BookingType.LIVE
                    && s.getQueuePosition() != null) {
                map.put(String.valueOf(s.getId()), s.getQueuePosition());
            }
        }
        return map;
    }

    private void restoreLivePositions(long studioId, JsonNode positionsNode) {
        if (positionsNode == null || !positionsNode.isObject()) return;
        positionsNode.fields().forEachRemaining(entry -> {
            try {
                long sid = Long.parseLong(entry.getKey());
                int pos = entry.getValue().asInt();
                sessionRepo.findByIdAndStudioId(sid, studioId).ifPresent(s -> {
                    s.setQueuePosition(pos);
                    sessionRepo.save(s);
                });
            } catch (NumberFormatException ignored) {
                // Skip malformed keys
            }
        });
        sessionRepo.flush();
    }

    private void placeBehindArrivedLive(Session target, List<Session> daySessions, Map<Long, Booking> bookingsById) {
        List<Session> existingLive = daySessions.stream()
                .filter(s -> s.getRoomId().equals(target.getRoomId())
                        && s.getStatus() == SessionStatus.WAITING
                        && !s.getId().equals(target.getId())
                        && bookingsById.get(s.getBookingId()) != null
                        && bookingsById.get(s.getBookingId()).getType() == BookingType.LIVE)
                .sorted(Comparator
                        .comparingInt((Session s) -> s.getQueuePosition() == null ? Integer.MAX_VALUE : s.getQueuePosition())
                        .thenComparing(Session::getId))
                .toList();
        List<Session> arrived = new ArrayList<>();
        List<Session> unarrived = new ArrayList<>();
        for (Session s : existingLive) {
            Booking b = bookingsById.get(s.getBookingId());
            if (b != null && b.getArrivedAt() != null) arrived.add(s);
            else unarrived.add(s);
        }
        List<Session> ordered = new ArrayList<>(existingLive.size() + 1);
        ordered.addAll(arrived);
        ordered.add(target);
        ordered.addAll(unarrived);
        int pos = 1;
        for (Session s : ordered) {
            s.setQueuePosition(pos++);
            sessionRepo.save(s);
        }
        sessionRepo.flush();
    }

    private Map<String, Object> buildConvertToLiveSnapshot(
            List<Session> bookingWaiting, List<Session> daySessions, Map<Long, Booking> bookingsById) {
        List<Map<String, Object>> sessionSnapshots = new ArrayList<>(bookingWaiting.size());
        Map<String, Map<String, Integer>> positionsByRoom = new LinkedHashMap<>();
        for (Session ws : bookingWaiting) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sessionId", ws.getId());
            item.put("roomId", ws.getRoomId());
            item.put("previousCalledAt", ws.getCalledAt() != null ? ws.getCalledAt().toString() : "");
            item.put("previousMissedCalls", ws.getMissedCalls());
            item.put("previousQueuePosition", ws.getQueuePosition());
            item.put("previousScheduledStart", HHMM.format(ws.getScheduledStart()));
            sessionSnapshots.add(item);
            positionsByRoom.computeIfAbsent(
                    String.valueOf(ws.getRoomId()),
                    k -> snapshotLivePositions(ws.getRoomId(), daySessions, bookingsById));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("previousBookingType", BookingType.FIXED_TIME.name());
        payload.put("sessions", sessionSnapshots);
        payload.put("previousPositionsByRoom", positionsByRoom);
        return payload;
    }

    private void recalculateLiveEstimatedStarts(long studioId, OperatingDay day, Set<Long> roomIds, Instant now) {
        queueBridge.recalculateLiveEstimatedStarts(studioId, day, roomIds, now);
    }

    private List<Map<String, Object>> buildRoomQueueViews(
            Studio studio,
            OperatingDay day,
            List<Room> activeRooms,
            Map<Long, Booking> bookingsById,
            List<Session> sessionRows,
            Instant now) {
        List<Map<String, Object>> out = new ArrayList<>(activeRooms.size());
        for (Room r : activeRooms) {
            RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, r, bookingsById, sessionRows, now);
            out.add(queueBridge.toRoomQueueView(r, eval));
        }
        return out;
    }

    private Map<String, Object> findLatestUndoableEvent(
            long studioId, long operatingDayId, Map<Long, Booking> bookingsById, Instant now) {
        List<SessionEvent> recent = sessionEventRepo
                .findByStudioIdAndOperatingDayIdOrderByCreatedAtDescIdDesc(studioId, operatingDayId);
        Instant cutoff = now.minus(UNDO_WINDOW);
        for (SessionEvent ev : recent) {
            if (ev.getCreatedAt().isBefore(cutoff)) break;
            if (ev.getUndoneAt() != null) continue;
            if (!UNDOABLE_ACTIONS.contains(ev.getAction())) continue;
            // Ensure no later non-undone non-UNDO event blocks it
            boolean blocked = false;
            for (SessionEvent newer : recent) {
                if (newer.getId() <= ev.getId()) break;
                if (newer.getUndoneAt() != null || newer.getAction() == SessionEventAction.UNDO) continue;
                if (ev.getRoomId() != null && ev.getRoomId().equals(newer.getRoomId())) {
                    blocked = true;
                    break;
                }
                if (ev.getBookingId() != null && ev.getBookingId().equals(newer.getBookingId())) {
                    blocked = true;
                    break;
                }
            }
            if (blocked) continue;
            Booking b = ev.getBookingId() != null ? bookingsById.get(ev.getBookingId()) : null;
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", ev.getId());
            view.put("action", ev.getAction().name());
            view.put("roomId", ev.getRoomId());
            view.put("bookingId", ev.getBookingId());
            view.put("sessionId", ev.getSessionId());
            view.put("ticketNumber", b != null ? b.getTicketNumber() : null);
            view.put("guestName", b != null ? b.getGuestName() : null);
            view.put("createdAt", ev.getCreatedAt().toString());
            view.put("expiresAt", ev.getCreatedAt().plus(UNDO_WINDOW).toString());
            return view;
        }
        return null;
    }

    /** A slot reserved while an online Guest pays; it carries no Guest details because it is not a Booking yet. */
    private static Map<String, Object> toHoldView(BookingCheckout c) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("roomId", c.getRoomId());
        out.put("scheduledStart", HHMM.format(c.getScheduledStart()));
        out.put("durationMinutes", c.getDurationMinutes());
        out.put("expiresAt", c.getExpiresAt().toString());
        return out;
    }

    public static Map<String, Object> toBookingView(Booking b, List<Long> sessionIds) {
        return toBookingView(b, sessionIds, false);
    }

    public static Map<String, Object> toBookingView(Booking b, List<Long> sessionIds, boolean overrunWarning) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", b.getId());
        out.put("studioId", b.getStudioId());
        out.put("operatingDayId", b.getOperatingDayId());
        out.put("ticketNumber", b.getTicketNumber());
        out.put("guestName", b.getGuestName());
        out.put("staffNote", b.getStaffNote());
        out.put("createdById", b.getCreatedById());
        out.put("createdAt", b.getCreatedAt() != null ? b.getCreatedAt().toString() : null);
        out.put("source", b.getSource().name());
        out.put("type", b.getType().name());
        out.put("arrivedAt", b.getArrivedAt() != null ? b.getArrivedAt().toString() : null);
        out.put("guestPhone", b.getGuestPhone());
        out.put("packageName", b.getPackageName());
        out.put("priceVnd", b.getPriceVnd());
        out.put("paymentStatus", b.getPaymentStatus().name());
        out.put("paymentRef", b.getPaymentRef());
        out.put("unseen", b.getSource() == BookingSource.BOOKING_LINK && b.getSeenAt() == null);
        out.put("sessionIds", sessionIds);
        out.put("overrunWarning", overrunWarning);
        return out;
    }

    public static Map<String, Object> toSessionView(Session s, Booking parent, String roomName) {
        return toSessionView(s, parent, roomName, false, false, false);
    }

    public static Map<String, Object> toSessionView(Session s, Booking parent, String roomName, boolean overrunWarning) {
        return toSessionView(s, parent, roomName, overrunWarning, false, false);
    }

    public static Map<String, Object> toSessionView(
            Session s,
            Booking parent,
            String roomName,
            boolean overrunWarning,
            boolean arrivalWindowExpired,
            boolean callTimedOut) {
        int startMin = toMinutes(s.getScheduledStart());
        int endMin = startMin + s.getDurationMinutes();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", s.getId());
        out.put("studioId", s.getStudioId());
        out.put("operatingDayId", s.getOperatingDayId());
        out.put("bookingId", s.getBookingId());
        out.put("ticketNumber", parent != null ? parent.getTicketNumber() : null);
        out.put("guestName", parent != null ? parent.getGuestName() : "");
        out.put("bookingType", parent != null ? parent.getType().name() : BookingType.FIXED_TIME.name());
        out.put("arrivedAt", parent != null && parent.getArrivedAt() != null ? parent.getArrivedAt().toString() : null);
        out.put("roomId", s.getRoomId());
        out.put("roomName", roomName);
        out.put("sequenceOrder", s.getSequenceOrder());
        out.put("scheduledStart", HHMM.format(s.getScheduledStart()));
        out.put("scheduledEnd", formatMinutes(endMin));
        out.put("durationMinutes", s.getDurationMinutes());
        out.put("shootCount", s.getShootCount());
        out.put("themeId", s.getThemeId());
        out.put("themeName", s.getThemeName());
        out.put("status", s.getStatus().name());
        out.put("calledAt", s.getCalledAt() != null ? s.getCalledAt().toString() : null);
        out.put("queuePosition", s.getQueuePosition());
        out.put("missedCalls", s.getMissedCalls());
        out.put("startedAt", s.getStartedAt() != null ? s.getStartedAt().toString() : null);
        out.put("finishedAt", s.getFinishedAt() != null ? s.getFinishedAt().toString() : null);
        out.put("overrideUsed", s.isOverrideUsed());
        out.put("overrunWarning", overrunWarning);
        out.put("arrivalWindowExpired", arrivalWindowExpired);
        out.put("callTimedOut", callTimedOut);
        out.put("createdAt", s.getCreatedAt() != null ? s.getCreatedAt().toString() : null);
        return out;
    }

    static String sanitizeGuestName(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "Khách";
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    private static String sanitizeText(String raw, int maxLen) {
        if (raw == null) return "";
        String s = raw.trim();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private static int toMinutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    private static String formatMinutes(int totalMinutes) {
        int h = totalMinutes / 60;
        int m = totalMinutes % 60;
        return String.format("%02d:%02d", h, m);
    }
}
