package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.AccountRole;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.QrLink;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.QrLinkRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unified per-Booking Guests & Feedback directory scoped strictly to the caller's Studio (ADR-0001 & ADR-0002).
 * STAFF is restricted to today's GMT+7 Operating Day; OWNER_ADMIN / CO_ADMIN can query multi-day ranges.
 */
@Service
public class GuestsDirectoryService {
    private static final Set<String> VALID_RATING_FILTERS = Set.of("happy", "neutral", "sad", "unrated");

    private final OperatingDayRepository operatingDays;
    private final BookingRepository bookings;
    private final SessionRepository sessions;
    private final RoomRepository rooms;
    private final QrLinkRepository qrLinks;
    private final Clock clock;

    public GuestsDirectoryService(
            OperatingDayRepository operatingDays,
            BookingRepository bookings,
            SessionRepository sessions,
            RoomRepository rooms,
            QrLinkRepository qrLinks,
            Clock clock) {
        this.operatingDays = operatingDays;
        this.bookings = bookings;
        this.sessions = sessions;
        this.rooms = rooms;
        this.qrLinks = qrLinks;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listGuests(
            AuthPrincipal caller,
            String fromRaw,
            String toRaw,
            String queryRaw,
            String ratingRaw) {
        Instant now = clock.instant();
        LocalDate today = now.atZone(ClockConfig.STUDIO_ZONE).toLocalDate();

        LocalDate from = parseOptionalDate(fromRaw);
        LocalDate to = parseOptionalDate(toRaw);

        if (caller.role() == AccountRole.STAFF) {
            if ((from != null && !from.equals(today)) || (to != null && !to.equals(today))) {
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "FORBIDDEN",
                        "Nhân viên chỉ được xem danh sách Khách của Ngày hoạt động hôm nay");
            }
            from = today;
            to = today;
        } else {
            if (from == null && to == null) {
                from = today;
                to = today;
            } else if (from == null) {
                from = to;
            } else if (to == null) {
                to = from;
            }
            if (from.isAfter(to)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_DATE_RANGE",
                        "Ngày bắt đầu không thể lớn hơn ngày kết thúc");
            }
        }

        String ratingFilter = normalizeRatingFilter(ratingRaw);
        String needle = queryRaw == null ? "" : queryRaw.trim().toLowerCase(Locale.ROOT);

        long studioId = caller.studioId();
        List<OperatingDay> days = operatingDays.findByStudioIdAndDayDateBetweenOrderByDayDateDesc(studioId, from, to);

        List<Map<String, Object>> records = new ArrayList<>();
        if (!days.isEmpty()) {
            Map<Long, OperatingDay> dayById = new HashMap<>();
            List<Long> dayIds = new ArrayList<>(days.size());
            for (OperatingDay day : days) {
                dayById.put(day.getId(), day);
                dayIds.add(day.getId());
            }

            List<Booking> studioBookings = bookings.findByStudioIdAndOperatingDayIdInOrderByCreatedAtDescIdDesc(
                    studioId, dayIds);

            // Deterministic ordering: newest Operating Day first, then ticketNumber descending
            studioBookings.sort(Comparator
                    .comparing((Booking b) -> dayById.get(b.getOperatingDayId()).getDayDate()).reversed()
                    .thenComparing(Comparator.comparingInt(Booking::getTicketNumber).reversed())
                    .thenComparing(Comparator.comparingLong(Booking::getId).reversed()));

            List<Session> studioSessions = sessions
                    .findByStudioIdAndOperatingDayIdInOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, dayIds);
            Map<Long, List<Session>> sessionsByBooking = new HashMap<>();
            for (Session s : studioSessions) {
                sessionsByBooking.computeIfAbsent(s.getBookingId(), k -> new ArrayList<>()).add(s);
            }
            for (List<Session> list : sessionsByBooking.values()) {
                list.sort(Comparator.comparingInt(Session::getSequenceOrder).thenComparingLong(Session::getId));
            }

            Map<Long, Room> roomById = new HashMap<>();
            for (Room r : rooms.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId)) {
                roomById.put(r.getId(), r);
            }

            List<Long> bookingIds = studioBookings.stream().map(Booking::getId).toList();
            Map<Long, QrLink> qrByBooking = new HashMap<>();
            if (!bookingIds.isEmpty()) {
                for (QrLink qr : qrLinks.findByBookingIdIn(bookingIds)) {
                    if (studioId == qr.getStudioId()) {
                        qrByBooking.put(qr.getBookingId(), qr);
                    }
                }
            }

            for (Booking booking : studioBookings) {
                OperatingDay day = dayById.get(booking.getOperatingDayId());
                List<Session> bSessions = sessionsByBooking.getOrDefault(booking.getId(), List.of());
                QrLink qr = qrByBooking.get(booking.getId());

                String rating = qr != null && qr.getRating() != null && !qr.getRating().isBlank()
                        ? qr.getRating().trim().toLowerCase(Locale.ROOT)
                        : null;

                if (!matchesRating(rating, ratingFilter)) {
                    continue;
                }

                List<Map<String, Object>> roomsVisited = new ArrayList<>();
                Set<Long> seenRoomIds = new LinkedHashSet<>();
                List<String> sessionStatuses = new ArrayList<>(bSessions.size());
                List<String> roomNamesForSearch = new ArrayList<>();

                for (Session s : bSessions) {
                    sessionStatuses.add(effectiveStatus(s, now).name());
                    if (seenRoomIds.add(s.getRoomId())) {
                        Room r = roomById.get(s.getRoomId());
                        String roomName = r != null ? r.getName() : ("Room #" + s.getRoomId());
                        boolean archived = r != null && !r.isActive();
                        Map<String, Object> roomItem = new LinkedHashMap<>();
                        roomItem.put("roomId", s.getRoomId());
                        roomItem.put("name", roomName);
                        roomItem.put("archived", archived);
                        roomsVisited.add(roomItem);
                        roomNamesForSearch.add(roomName);
                    }
                }

                String feedback = qr != null && qr.getFeedback() != null ? qr.getFeedback() : "";
                String source = qr != null && qr.getSource() != null && !qr.getSource().isBlank()
                        ? qr.getSource()
                        : null;
                String social = qr != null && qr.getSocial() != null && !qr.getSocial().isBlank()
                        ? qr.getSocial()
                        : null;
                String profileName = qr != null && qr.getProfileName() != null && !qr.getProfileName().isBlank()
                        ? qr.getProfileName()
                        : null;

                if (!needle.isEmpty()
                        && !matchesQuery(needle, booking, profileName, feedback, source, social, roomNamesForSearch)) {
                    continue;
                }

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("bookingId", booking.getId());
                row.put("dayDate", day.getDayDate().toString());
                row.put("isToday", day.getDayDate().equals(today));
                row.put("ticketNumber", booking.getTicketNumber());
                row.put("guestName", booking.getGuestName());
                row.put("guestPhone", booking.getGuestPhone());
                row.put("profileName", profileName);
                row.put("staffNote", booking.getStaffNote() == null ? "" : booking.getStaffNote());
                row.put("roomsVisited", roomsVisited);
                row.put("sessionStatuses", sessionStatuses);
                row.put("sessionCount", bSessions.size());
                row.put("hasQrLink", qr != null);
                row.put("firstVisit", qr != null ? qr.getFirstVisit() : null);
                row.put("source", source);
                row.put("social", social);
                row.put("rating", rating);
                row.put("feedback", feedback);
                row.put("createdAt", booking.getCreatedAt().toString());
                records.add(row);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", from.toString());
        out.put("to", to.toString());
        out.put("today", today.toString());
        out.put("timezone", ClockConfig.STUDIO_ZONE.getId());
        out.put("serverNow", now.toString());
        out.put("totalCount", records.size());
        out.put("guests", records);
        return out;
    }

    static LocalDate parseOptionalDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DATE_RANGE",
                    "Định dạng ngày phải là YYYY-MM-DD");
        }
    }

    static SessionStatus effectiveStatus(Session session, Instant now) {
        if (session.getStatus() == SessionStatus.ON_AIR && session.getStartedAt() != null) {
            Instant due = session.getStartedAt().plusSeconds(session.getDurationMinutes() * 60L);
            if (!now.isBefore(due)) {
                return SessionStatus.REMIND;
            }
        }
        return session.getStatus();
    }

    private static String normalizeRatingFilter(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!VALID_RATING_FILTERS.contains(normalized)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_RATING",
                    "Bộ lọc đánh giá không hợp lệ");
        }
        return normalized;
    }

    private static boolean matchesRating(String rating, String filter) {
        if (filter.isEmpty()) return true;
        if ("unrated".equals(filter)) return rating == null;
        return filter.equals(rating);
    }

    private static boolean matchesQuery(
            String needle,
            Booking booking,
            String profileName,
            String feedback,
            String source,
            String social,
            List<String> roomNames) {
        if (containsIgnoreCase(booking.getGuestName(), needle)) return true;
        if (containsIgnoreCase(profileName, needle)) return true;
        if (containsIgnoreCase(booking.getStaffNote(), needle)) return true;
        if (containsIgnoreCase("#" + booking.getTicketNumber(), needle)) return true;
        if (containsIgnoreCase(feedback, needle)) return true;
        if (containsIgnoreCase(source, needle)) return true;
        if (containsIgnoreCase(social, needle)) return true;
        for (String r : roomNames) {
            if (containsIgnoreCase(r, needle)) return true;
        }
        return false;
    }

    private static boolean containsIgnoreCase(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }
}
