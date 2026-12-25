package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private static final Pattern HHMM_PATTERN = Pattern.compile("^\\d{2}:\\d{2}$");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final OperatingDayService operatingDays;
    private final OperatingDayRepository operatingDayRepo;
    private final RoomRepository roomRepo;
    private final BookingRepository bookingRepo;
    private final SessionRepository sessionRepo;
    private final Clock clock;

    public record SegmentInput(Long roomId, String scheduledStart, Integer durationMinutes) {}

    private record ValidatedSegment(Room room, LocalTime start, int startMin, int endMin, int durationMinutes) {}

    public QueueBoardService(
            OperatingDayService operatingDays,
            OperatingDayRepository operatingDayRepo,
            RoomRepository roomRepo,
            BookingRepository bookingRepo,
            SessionRepository sessionRepo,
            Clock clock) {
        this.operatingDays = operatingDays;
        this.operatingDayRepo = operatingDayRepo;
        this.roomRepo = roomRepo;
        this.bookingRepo = bookingRepo;
        this.sessionRepo = sessionRepo;
        this.clock = clock;
    }

    /**
     * Reads today's GMT+7 Operating Day board for the Studio, supporting cheap delta polling via ?since=<revision>.
     */
    @Transactional
    public Map<String, Object> getBoard(long studioId, Long sinceRevision) {
        OperatingDay day = operatingDays.getOrCreateToday(studioId);
        Instant now = Instant.now(clock);
        if (sinceRevision != null && sinceRevision.equals(day.getRevision())) {
            Map<String, Object> unchanged = new LinkedHashMap<>();
            unchanged.put("unchanged", true);
            unchanged.put("revision", day.getRevision());
            unchanged.put("serverNow", now.toString());
            unchanged.put("dayDate", day.getDayDate().toString());
            return unchanged;
        }
        return buildBoardPayload(studioId, day, now);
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
        List<Map<String, Object>> activeRoomViews = new ArrayList<>();
        for (Room r : allRooms) {
            roomNames.put(r.getId(), r.getName());
            if (r.isActive()) {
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

        List<Map<String, Object>> bookingViews = new ArrayList<>(bookingRows.size());
        for (Booking b : bookingRows) {
            bookingViews.add(toBookingView(b, sessionIdsByBooking.getOrDefault(b.getId(), List.of())));
        }

        List<Map<String, Object>> sessionViews = new ArrayList<>(sessionRows.size());
        for (Session s : sessionRows) {
            Booking parent = bookingsById.get(s.getBookingId());
            sessionViews.add(toSessionView(s, parent, roomNames.getOrDefault(s.getRoomId(), "")));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("unchanged", false);
        out.put("operatingDay", operatingDays.toView(day));
        out.put("rooms", activeRoomViews);
        out.put("bookings", bookingViews);
        out.put("sessions", sessionViews);
        out.put("revision", day.getRevision());
        out.put("serverNow", now.toString());
        return out;
    }

    public static Map<String, Object> toBookingView(Booking b, List<Long> sessionIds) {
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
        return out;
    }

    public static Map<String, Object> toSessionView(Session s, Booking parent, String roomName) {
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
