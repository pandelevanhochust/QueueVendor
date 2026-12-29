package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.BookingType;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.RoomTheme;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The one place that puts Sessions on the board, shared by Staff and Guests (ADR-0004).
 * Every caller must hold the Operating Day row lock, which is what makes check-then-insert safe.
 */
@Component
public class BookingPlacement {
    private static final int MAX_SEGMENTS = 12;
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    /** A requested Session block. Without {@code durationMinutes} the Room's duration rule decides the length. */
    public record SegmentInput(
            Long roomId, String scheduledStart, Integer durationMinutes, Integer shootCount, Long themeId) {}

    /** A checked block that fits the Operating Hours and overlaps nothing. */
    public record Segment(Room room, RoomTheme theme, LocalTime start, int durationMinutes, int shootCount) {
        int startMin() {
            return toMinutes(start);
        }

        int endMin() {
            return startMin() + durationMinutes;
        }
    }

    private final RoomRepository rooms;
    private final RoomThemeService themes;
    private final BookingRepository bookings;
    private final SessionRepository sessions;
    private final OperatingDayRepository operatingDays;
    private final RoomSchedule schedule;
    private final RoomReservationService roomReservations;

    public BookingPlacement(RoomRepository rooms, RoomThemeService themes, BookingRepository bookings,
                            SessionRepository sessions, OperatingDayRepository operatingDays, RoomSchedule schedule,
                            RoomReservationService roomReservations) {
        this.rooms = rooms;
        this.themes = themes;
        this.bookings = bookings;
        this.sessions = sessions;
        this.operatingDays = operatingDays;
        this.schedule = schedule;
        this.roomReservations = roomReservations;
    }

    /** Validates blocks in the order the Guest will visit them. {@code checkoutToken} may claim its own hold. */
    public List<Segment> plan(OperatingDay day, List<SegmentInput> inputs, String checkoutToken, Instant now) {
        return plan(day, inputs, BookingType.FIXED_TIME, checkoutToken, now);
    }

    public List<Segment> plan(
            OperatingDay day,
            List<SegmentInput> inputs,
            BookingType bookingType,
            String checkoutToken,
            Instant now) {
        if (inputs == null || inputs.isEmpty() || inputs.size() > MAX_SEGMENTS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_SEGMENTS",
                    "Vui lòng chọn từ 1 đến 12 ca chụp cho Lượt đặt");
        }
        List<Segment> plan = new ArrayList<>(inputs.size());
        for (SegmentInput input : inputs) plan.add(resolve(day, input, bookingType, now));
        if (bookingType != BookingType.LIVE) {
            plan.sort(Comparator.comparingInt(Segment::startMin).thenComparingInt(Segment::endMin));

            for (int i = 1; i < plan.size(); i++) {
                if (plan.get(i).startMin() < plan.get(i - 1).endMin()) {
                    throw new ApiException(HttpStatus.CONFLICT, "BOOKING_OVERLAP",
                            "Các ca chụp trong cùng một Lượt đặt không thể chồng chéo thời gian");
                }
            }

            List<Session> active = sessions.findByStudioIdAndOperatingDayIdAndStatusIn(
                    day.getStudioId(), day.getId(), SessionStatus.ACTIVE_STATUSES);
            Map<Long, Booking> bookingsById = new HashMap<>();
            for (Booking b : bookings.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(
                    day.getStudioId(), day.getId())) {
                bookingsById.put(b.getId(), b);
            }
            for (Segment seg : plan) {
                for (Session s : active) {
                    // WAITING LIVE Sessions hold no fixed slot; their estimated scheduledStart dynamically shifts
                    // around Fixed-Time Bookings and must not block Fixed-Time placement or payment confirmation.
                    if (s.getStatus() == SessionStatus.WAITING) {
                        Booking parent = bookingsById.get(s.getBookingId());
                        if (parent != null && parent.getType() == BookingType.LIVE) {
                            continue;
                        }
                    }
                    int start = toMinutes(s.getScheduledStart());
                    if (s.getRoomId().equals(seg.room().getId())
                            && seg.startMin() < start + s.getDurationMinutes() && start < seg.endMin()) {
                        throw slotConflict(seg.room(), seg.start());
                    }
                }
                requireNotHeld(day, seg.room(), seg.start(), seg.durationMinutes(), checkoutToken, now);
            }
        }
        return plan;
    }

    /** Takes the next ticket number and saves the Booking (its Guest and payment fields already set) with Sessions. */
    public List<Session> commit(OperatingDay day, Booking booking, List<Segment> plan, Instant now) {
        return commit(day, booking, plan, null, now);
    }

    /**
     * Takes the next ticket number, saves Booking + Sessions, and creates (or promotes from {@code checkoutToken})
     * PostgreSQL {@code room_reservation} rows for FIXED_TIME Sessions. LIVE Bookings never create reservations.
     */
    public List<Session> commit(
            OperatingDay day, Booking booking, List<Segment> plan, String checkoutToken, Instant now) {
        booking.setStudioId(day.getStudioId());
        booking.setOperatingDayId(day.getId());
        booking.setTicketNumber(day.getNextTicketNumber());
        booking.setCreatedAt(now);
        day.setNextTicketNumber(day.getNextTicketNumber() + 1);
        day.bumpRevision();
        operatingDays.save(day);
        bookings.saveAndFlush(booking);

        Map<Long, Integer> nextQueuePosByRoom = new HashMap<>();
        if (booking.getType() == BookingType.LIVE) {
            List<Session> waiting = sessions.findByStudioIdAndOperatingDayIdAndStatusIn(
                    day.getStudioId(), day.getId(), List.of(SessionStatus.WAITING));
            for (Session ws : waiting) {
                if (ws.getQueuePosition() != null) {
                    nextQueuePosByRoom.merge(ws.getRoomId(), ws.getQueuePosition(), Math::max);
                }
            }
        }

        List<Session> created = new ArrayList<>(plan.size());
        for (int i = 0; i < plan.size(); i++) {
            Segment seg = plan.get(i);
            Session s = new Session();
            s.setStudioId(day.getStudioId());
            s.setOperatingDayId(day.getId());
            s.setBookingId(booking.getId());
            s.setRoomId(seg.room().getId());
            s.setSequenceOrder(created.size() + 1);
            s.setScheduledStart(seg.start());
            s.setDurationMinutes(seg.durationMinutes());
            s.setShootCount(seg.shootCount());
            if (booking.getType() == BookingType.LIVE) {
                int pos = nextQueuePosByRoom.merge(seg.room().getId(), 1, Integer::sum);
                s.setQueuePosition(pos);
            }
            if (seg.theme() != null) {
                s.setThemeId(seg.theme().getId());
                s.setThemeName(seg.theme().getName());
            }
            s.setStatus(SessionStatus.WAITING);
            s.setCreatedAt(now);
            Session saved = sessions.saveAndFlush(s);
            created.add(saved);

            if (booking.getType() == BookingType.FIXED_TIME) {
                boolean promoted = checkoutToken != null
                        && i == 0
                        && roomReservations.promoteCheckoutToSession(checkoutToken, saved.getId());
                if (!promoted) {
                    roomReservations.reserveForSession(
                            day, seg.room(), saved.getId(), seg.start(), seg.durationMinutes(), now);
                }
            }
        }
        return created;
    }

    /** Refuses a slot that another Guest is paying for right now, even for an Admin override. */
    void requireNotHeld(OperatingDay day, Room room, LocalTime start, int minutes, String checkoutToken, Instant now) {
        int from = toMinutes(start);
        if (schedule.isHeldByCheckout(day.getStudioId(), day.getId(), room.getId(), from, from + minutes,
                now, checkoutToken)) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_HELD_ONLINE",
                    Map.of("roomName", room.getName(), "scheduledStart", HHMM.format(start)),
                    "Khung giờ này đang được giữ cho khách thanh toán trực tuyến. Vui lòng chọn giờ khác");
        }
    }

    static ApiException slotConflict(Room room, LocalTime start) {
        return new ApiException(HttpStatus.CONFLICT, "SLOT_CONFLICT",
                Map.of("roomName", room.getName(), "scheduledStart", HHMM.format(start)),
                "Khung giờ này đã có ca chụp khác. Vui lòng chọn giờ khác");
    }

    static void requireWithinHours(OperatingDay day, int startMin, int endMin) {
        if (startMin < toMinutes(day.getOpenTime()) || endMin > toMinutes(day.getCloseTime())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OUTSIDE_OPERATING_HOURS",
                    Map.of("openTime", HHMM.format(day.getOpenTime()), "closeTime", HHMM.format(day.getCloseTime())),
                    "Thời gian chụp nằm ngoài Giờ hoạt động của Studio");
        }
    }

    /** Any minute is a valid start, so blocks can sit directly against their neighbours. */
    static LocalTime parseStart(String raw) {
        String s = raw == null ? "" : raw.trim();
        try {
            if (s.length() == 5) return LocalTime.parse(s, HHMM);
        } catch (DateTimeParseException ignored) {
            // Reported below with the other malformed values.
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIME_FORMAT",
                "Giờ bắt đầu phải theo định dạng 24 giờ HH:mm");
    }

    static int toMinutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    private Segment resolve(OperatingDay day, SegmentInput input, BookingType bookingType, Instant now) {
        if (input == null || input.roomId() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_SEGMENTS",
                    "Vui lòng chọn Phòng hợp lệ cho từng ca chụp");
        }
        Room room = rooms.findByIdAndStudioId(input.roomId(), day.getStudioId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND",
                        "Không tìm thấy Phòng trong Studio này"));
        if (!room.isActive()) {
            throw new ApiException(HttpStatus.CONFLICT, "ROOM_ARCHIVED", Map.of("roomName", room.getName()),
                    "Phòng này đã được lưu trữ và không thể nhận Lượt đặt mới");
        }
        int shoots = input.shootCount() == null ? 1 : input.shootCount();
        if (shoots < 1 || shoots > SessionDurationPolicy.MAX_SHOOTS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SHOOT_COUNT",
                    Map.of("max", SessionDurationPolicy.MAX_SHOOTS), "Số lượt chụp không hợp lệ");
        }
        int minutes = input.durationMinutes() != null
                ? input.durationMinutes()
                : SessionDurationPolicy.minutesFor(room, shoots);
        if (minutes < SessionDurationPolicy.MIN_SESSION_MINUTES || minutes > SessionDurationPolicy.MAX_SESSION_MINUTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION",
                    Map.of("min", SessionDurationPolicy.MIN_SESSION_MINUTES,
                            "max", SessionDurationPolicy.MAX_SESSION_MINUTES),
                    "Thời lượng chụp phải từ 5 đến 480 phút");
        }
        LocalTime start;
        if (bookingType == BookingType.LIVE && (input.scheduledStart() == null || input.scheduledStart().isBlank())) {
            int nowMin = Math.max(toMinutes(day.getOpenTime()), RoomQueueBridge.toDayMinute(day, now));
            start = RoomQueueBridge.fromMinutes(Math.min(nowMin, Math.max(0, toMinutes(day.getCloseTime()) - minutes)));
        } else {
            start = parseStart(input.scheduledStart());
        }
        RoomTheme theme = input.themeId() == null
                ? null
                : themes.requireInRoom(day.getStudioId(), room.getId(), input.themeId());
        Segment seg = new Segment(room, theme, start, minutes, shoots);
        if (bookingType != BookingType.LIVE) {
            requireWithinHours(day, seg.startMin(), seg.endMin());
        }
        return seg;
    }

    /** Room names by id, for building responses without another query. */
    static Map<Long, String> roomNames(List<Segment> plan) {
        Map<Long, String> names = new HashMap<>();
        for (Segment seg : plan) names.put(seg.room().getId(), seg.room().getName());
        return names;
    }
}
