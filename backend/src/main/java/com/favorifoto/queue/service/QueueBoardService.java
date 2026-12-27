package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.QrLinkRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Normalized Queue Board query & atomic multi-segment Booking service (ADR-0001 & ADR-0002).
 * All queries and mutations are strictly scoped by studioId and locked on today's GMT+7 OperatingDay row.
 */
@Service
public class QueueBoardService {
    private static final int MAX_SEGMENTS = 12;
    private static final int MIN_DURATION = 5;
    private static final int MAX_DURATION = 120;
    private static final Duration NEXT_GUEST_REMINDER_DELAY = Duration.ofMinutes(2);
    private static final Set<SessionStatus> LIVE_IN_ROOM_STATUSES = EnumSet.of(SessionStatus.ON_AIR, SessionStatus.REMIND);
    private static final Pattern HHMM_PATTERN = Pattern.compile("^\\d{2}:\\d{2}$");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final OperatingDayService operatingDays;
    private final OperatingDayRepository operatingDayRepo;
    private final RoomRepository roomRepo;
    private final BookingRepository bookingRepo;
    private final SessionRepository sessionRepo;
    private final QrLinkRepository qrLinkRepo;
    private final Clock clock;

    public record SegmentInput(Long roomId, String scheduledStart, Integer durationMinutes) {}

    private record ValidatedSegment(Room room, LocalTime start, int startMin, int endMin, int durationMinutes) {}

    private record OverrunResult(Set<Long> bookingIds, Set<Long> sessionIds) {}

    public QueueBoardService(
            OperatingDayService operatingDays,
            OperatingDayRepository operatingDayRepo,
            RoomRepository roomRepo,
            BookingRepository bookingRepo,
            SessionRepository sessionRepo,
            QrLinkRepository qrLinkRepo,
            Clock clock) {
        this.operatingDays = operatingDays;
        this.operatingDayRepo = operatingDayRepo;
        this.roomRepo = roomRepo;
        this.bookingRepo = bookingRepo;
        this.sessionRepo = sessionRepo;
        this.qrLinkRepo = qrLinkRepo;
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
            OverrunResult overruns = computeOverruns(day, sessionRows, now);
            List<Map<String, Object>> reminders = computeNextGuestReminders(activeRooms, bookingsById, sessionRows, now);

            Map<String, Object> unchanged = new LinkedHashMap<>();
            unchanged.put("unchanged", true);
            unchanged.put("revision", day.getRevision());
            unchanged.put("serverNow", now.toString());
            unchanged.put("dayDate", day.getDayDate().toString());
            unchanged.put("nextGuestReminders", reminders);
            unchanged.put("overrunBookingIds", overruns.bookingIds().stream().sorted().toList());
            unchanged.put("overrunSessionIds", overruns.sessionIds().stream().sorted().toList());
            return unchanged;
        }
        return buildBoardPayload(studioId, day, now);
    }

    /**
     * Starts an eligible WAITING Session (WAITING -> ON_AIR).
     * Enforces:
     * 1) Earliest unfinished WAITING Session in the Room starts first.
     * 2) Single ON_AIR / REMIND Session per Room.
     * 3) No concurrent ON_AIR / REMIND Session for the same Booking.
     * Idempotent when already ON_AIR without churning revision.
     */
    @Transactional
    public Map<String, Object> startSession(long studioId, long sessionId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = sweepExpiredOnAirSessions(studioId, day, now, true);

        Session target = requireTodaySession(studioId, day.getId(), sessionId);
        if (target.getStatus() == SessionStatus.ON_AIR) {
            return buildSessionActionResponse(studioId, day, target, now, false);
        }
        if (target.getStatus() != SessionStatus.WAITING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_SESSION_STATUS",
                    Map.of("status", target.getStatus().name()),
                    "Ca chụp này không thể bắt đầu ở trạng thái hiện tại");
        }

        List<Session> daySessions = sessionRepo.findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                studioId, day.getId());

        // 1) Single ON_AIR / REMIND per Room
        for (Session s : daySessions) {
            if (s.getRoomId().equals(target.getRoomId()) && LIVE_IN_ROOM_STATUSES.contains(s.getStatus())) {
                String roomName = resolveRoomName(studioId, target.getRoomId());
                throw new ApiException(HttpStatus.CONFLICT, "ROOM_BUSY",
                        Map.of("roomName", roomName),
                        "Phòng đang có ca chụp khác. Vui lòng hoàn tất ca hiện tại trước");
            }
        }

        // 2) Earliest unfinished WAITING Session in the Room must start first
        for (Session s : daySessions) {
            if (s.getRoomId().equals(target.getRoomId())
                    && s.getStatus() == SessionStatus.WAITING
                    && !s.getId().equals(target.getId())
                    && s.getScheduledStart().isBefore(target.getScheduledStart())) {
                Booking earlierBooking = bookingRepo.findByIdAndStudioId(s.getBookingId(), studioId).orElse(null);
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

        // 3) No concurrent ON_AIR / REMIND Session for the same Booking
        for (Session s : daySessions) {
            if (s.getBookingId().equals(target.getBookingId())
                    && !s.getId().equals(target.getId())
                    && LIVE_IN_ROOM_STATUSES.contains(s.getStatus())) {
                String busyRoomName = resolveRoomName(studioId, s.getRoomId());
                Booking parent = bookingRepo.findByIdAndStudioId(target.getBookingId(), studioId).orElse(null);
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("roomName", busyRoomName);
                if (parent != null) params.put("ticketNumber", parent.getTicketNumber());
                throw new ApiException(HttpStatus.CONFLICT, "BOOKING_ALREADY_ON_AIR",
                        params,
                        "Lượt đặt này đang chụp ở một Phòng khác. Vui lòng hoàn tất ca trước khi mời vào phòng tiếp theo");
            }
        }

        target.setStatus(SessionStatus.ON_AIR);
        target.setStartedAt(now);
        target.setFinishedAt(null);
        sessionRepo.saveAndFlush(target);
        syncQrLinkExpiration(day, target.getBookingId(), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return buildSessionActionResponse(studioId, day, target, now, true);
    }

    /**
     * Finishes an ON_AIR or REMIND Session (-> DONE).
     * Idempotent when already DONE without churning revision or altering finishedAt.
     */
    @Transactional
    public Map<String, Object> finishSession(long studioId, long sessionId) {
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

        target.setStatus(SessionStatus.DONE);
        target.setFinishedAt(now);
        sessionRepo.saveAndFlush(target);
        syncQrLinkExpiration(day, target.getBookingId(), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return buildSessionActionResponse(studioId, day, target, now, true);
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
        target.setFinishedAt(now);
        sessionRepo.saveAndFlush(target);
        syncQrLinkExpiration(day, target.getBookingId(), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return buildSessionActionResponse(studioId, day, target, now, true);
    }

    /**
     * Moves a WAITING Session to another 5-minute time or active Room within today's Operating Hours.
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
                ? parseFiveMinTime(scheduledStartRaw)
                : target.getScheduledStart();
        int openMin = toMinutes(day.getOpenTime());
        int closeMin = toMinutes(day.getCloseTime());
        int newStartMin = toMinutes(newStart);
        int newEndMin = newStartMin + target.getDurationMinutes();

        if (newStartMin < openMin || newEndMin > closeMin) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OUTSIDE_OPERATING_HOURS",
                    Map.of("openTime", HHMM.format(day.getOpenTime()),
                            "closeTime", HHMM.format(day.getCloseTime())),
                    "Thời gian chụp nằm ngoài Giờ hoạt động của Studio");
        }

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
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_CONFLICT",
                    Map.of("roomName", targetRoom.getName(),
                            "scheduledStart", HHMM.format(newStart)),
                    "Khung giờ này đã có ca chụp khác. Vui lòng chọn giờ khác");
        }

        target.setRoomId(targetRoom.getId());
        target.setScheduledStart(newStart);
        target.setOverrideUsed(override && roomOverlap);
        sessionRepo.saveAndFlush(target);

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

        OperatingDay lockedDay = alreadyLocked
                ? day
                : operatingDayRepo.lockById(day.getId()).orElse(day);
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
     */
    @Transactional
    public Map<String, Object> createBooking(
            long studioId,
            long createdById,
            String guestNameRaw,
            String staffNoteRaw,
            List<SegmentInput> rawSegments) {
        if (rawSegments == null || rawSegments.isEmpty() || rawSegments.size() > MAX_SEGMENTS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_SEGMENTS",
                    "Vui lòng chọn từ 1 đến 12 ca chụp cho Lượt đặt");
        }

        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        int openMin = toMinutes(day.getOpenTime());
        int closeMin = toMinutes(day.getCloseTime());

        Map<Long, Room> roomCache = new HashMap<>();
        List<ValidatedSegment> validated = new ArrayList<>(rawSegments.size());
        for (SegmentInput seg : rawSegments) {
            if (seg == null || seg.roomId() == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_SEGMENTS",
                        "Vui lòng chọn Phòng hợp lệ cho từng ca chụp");
            }
            Room room = roomCache.computeIfAbsent(seg.roomId(), id -> roomRepo.findByIdAndStudioId(id, studioId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND",
                            "Không tìm thấy Phòng trong Studio này")));
            if (!room.isActive()) {
                throw new ApiException(HttpStatus.CONFLICT, "ROOM_ARCHIVED",
                        Map.of("roomName", room.getName()),
                        "Phòng này đã được lưu trữ và không thể nhận Lượt đặt mới");
            }

            LocalTime start = parseFiveMinTime(seg.scheduledStart());
            int duration = seg.durationMinutes() == null
                    ? room.getDefaultDurationMinutes()
                    : validateDuration(seg.durationMinutes());
            int startMin = toMinutes(start);
            int endMin = startMin + duration;

            if (startMin < openMin || endMin > closeMin) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "OUTSIDE_OPERATING_HOURS",
                        Map.of("openTime", HHMM.format(day.getOpenTime()),
                                "closeTime", HHMM.format(day.getCloseTime())),
                        "Thời gian chụp nằm ngoài Giờ hoạt động của Studio");
            }

            validated.add(new ValidatedSegment(room, start, startMin, endMin, duration));
        }

        // Order segments chronologically so sequenceOrder follows the guest's itinerary
        validated.sort(Comparator.comparingInt(ValidatedSegment::startMin)
                .thenComparingInt(ValidatedSegment::endMin));

        // 1) Enforce no overlap between Sessions in the same Booking (adjacent back-to-back is allowed)
        for (int i = 0; i < validated.size() - 1; i++) {
            ValidatedSegment a = validated.get(i);
            ValidatedSegment b = validated.get(i + 1);
            if (b.startMin() < a.endMin()) {
                throw new ApiException(HttpStatus.CONFLICT, "BOOKING_OVERLAP",
                        "Các ca chụp trong cùng một Lượt đặt không thể chồng chéo thời gian");
            }
        }

        // 2) Enforce no overlap with active Sessions (WAITING, ON_AIR, REMIND) in each target Room
        List<Session> activeSessions = sessionRepo.findByStudioIdAndOperatingDayIdAndStatusIn(
                studioId, day.getId(), SessionStatus.ACTIVE_STATUSES);
        for (ValidatedSegment seg : validated) {
            for (Session existing : activeSessions) {
                if (!existing.getRoomId().equals(seg.room().getId())) continue;
                int exStart = toMinutes(existing.getScheduledStart());
                int exEnd = exStart + existing.getDurationMinutes();
                if (seg.startMin() < exEnd && exStart < seg.endMin()) {
                    throw new ApiException(HttpStatus.CONFLICT, "SLOT_CONFLICT",
                            Map.of("roomName", seg.room().getName(),
                                    "scheduledStart", HHMM.format(seg.start())),
                            "Khung giờ này đã có ca chụp khác. Vui lòng chọn giờ khác");
                }
            }
        }

        Instant now = Instant.now(clock);
        String guestName = sanitizeGuestName(guestNameRaw);
        String staffNote = sanitizeText(staffNoteRaw, 500);

        int ticketNumber = day.getNextTicketNumber();
        day.setNextTicketNumber(ticketNumber + 1);
        day.bumpRevision();
        operatingDayRepo.save(day);

        Booking booking = new Booking();
        booking.setStudioId(studioId);
        booking.setOperatingDayId(day.getId());
        booking.setTicketNumber(ticketNumber);
        booking.setGuestName(guestName);
        booking.setStaffNote(staffNote);
        booking.setCreatedById(createdById);
        booking.setCreatedAt(now);
        booking = bookingRepo.saveAndFlush(booking);

        List<Session> createdSessions = new ArrayList<>(validated.size());
        int seq = 1;
        for (ValidatedSegment seg : validated) {
            Session session = new Session();
            session.setStudioId(studioId);
            session.setOperatingDayId(day.getId());
            session.setBookingId(booking.getId());
            session.setRoomId(seg.room().getId());
            session.setSequenceOrder(seq++);
            session.setScheduledStart(seg.start());
            session.setDurationMinutes(seg.durationMinutes());
            session.setStatus(SessionStatus.WAITING);
            session.setOverrideUsed(false);
            session.setCreatedAt(now);
            createdSessions.add(sessionRepo.save(session));
        }
        sessionRepo.flush();

        Map<Long, String> roomNames = new HashMap<>();
        for (Room r : roomCache.values()) roomNames.put(r.getId(), r.getName());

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

    public Map<String, Object> buildBoardPayload(long studioId, OperatingDay day, Instant now) {
        List<Room> allRooms = roomRepo.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
        Map<Long, String> roomNames = new HashMap<>();
        List<Room> activeRooms = new ArrayList<>();
        List<Map<String, Object>> activeRoomViews = new ArrayList<>();
        for (Room r : allRooms) {
            roomNames.put(r.getId(), r.getName());
            if (r.isActive()) {
                activeRooms.add(r);
                activeRoomViews.add(RoomService.toView(r));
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

        OverrunResult overruns = computeOverruns(day, sessionRows, now);
        List<Map<String, Object>> reminders = computeNextGuestReminders(activeRooms, bookingsById, sessionRows, now);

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
            sessionViews.add(toSessionView(
                    s,
                    parent,
                    roomNames.getOrDefault(s.getRoomId(), ""),
                    overruns.sessionIds().contains(s.getId())));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("unchanged", false);
        out.put("operatingDay", operatingDays.toView(day));
        out.put("rooms", activeRoomViews);
        out.put("bookings", bookingViews);
        out.put("sessions", sessionViews);
        out.put("nextGuestReminders", reminders);
        out.put("overrunBookingIds", overruns.bookingIds().stream().sorted().toList());
        out.put("overrunSessionIds", overruns.sessionIds().stream().sorted().toList());
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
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
        out.put("sessionIds", sessionIds);
        out.put("overrunWarning", overrunWarning);
        return out;
    }

    public static Map<String, Object> toSessionView(Session s, Booking parent, String roomName) {
        return toSessionView(s, parent, roomName, false);
    }

    public static Map<String, Object> toSessionView(Session s, Booking parent, String roomName, boolean overrunWarning) {
        int startMin = toMinutes(s.getScheduledStart());
        int endMin = startMin + s.getDurationMinutes();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", s.getId());
        out.put("studioId", s.getStudioId());
        out.put("operatingDayId", s.getOperatingDayId());
        out.put("bookingId", s.getBookingId());
        out.put("ticketNumber", parent != null ? parent.getTicketNumber() : null);
        out.put("guestName", parent != null ? parent.getGuestName() : "");
        out.put("roomId", s.getRoomId());
        out.put("roomName", roomName);
        out.put("sequenceOrder", s.getSequenceOrder());
        out.put("scheduledStart", HHMM.format(s.getScheduledStart()));
        out.put("scheduledEnd", formatMinutes(endMin));
        out.put("durationMinutes", s.getDurationMinutes());
        out.put("status", s.getStatus().name());
        out.put("startedAt", s.getStartedAt() != null ? s.getStartedAt().toString() : null);
        out.put("finishedAt", s.getFinishedAt() != null ? s.getFinishedAt().toString() : null);
        out.put("overrideUsed", s.isOverrideUsed());
        out.put("overrunWarning", overrunWarning);
        out.put("createdAt", s.getCreatedAt() != null ? s.getCreatedAt().toString() : null);
        return out;
    }

    private static LocalTime parseFiveMinTime(String raw) {
        if (raw == null || !HHMM_PATTERN.matcher(raw.trim()).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIME_FORMAT",
                    "Giờ bắt đầu phải theo định dạng 24 giờ HH:mm và theo bước 5 phút");
        }
        try {
            LocalTime t = LocalTime.parse(raw.trim(), HHMM);
            if (t.getMinute() % 5 != 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIME_FORMAT",
                        "Giờ bắt đầu phải theo bước 5 phút");
            }
            return t;
        } catch (DateTimeParseException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIME_FORMAT",
                    "Giờ bắt đầu phải theo định dạng 24 giờ HH:mm");
        }
    }

    private static int validateDuration(int minutes) {
        if (minutes < MIN_DURATION || minutes > MAX_DURATION || minutes % 5 != 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION",
                    Map.of("min", MIN_DURATION, "max", MAX_DURATION),
                    "Thời lượng chụp phải là bội số của 5 phút (từ 5 đến 120 phút)");
        }
        return minutes;
    }

    private static String sanitizeGuestName(String raw) {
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
