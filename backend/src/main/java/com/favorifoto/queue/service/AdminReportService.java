package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.Account;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.QrLink;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.entity.Shift;
import com.favorifoto.queue.entity.ShiftAction;
import com.favorifoto.queue.repo.AccountRepository;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.QrLinkRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.repo.ShiftRepository;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
 * Multi-day Studio Daily Reports aggregation and RFC-4180 UTF-8 CSV export (OWNER_ADMIN & CO_ADMIN only).
 * Preserves archived Rooms with historical Sessions and enforces strict Studio isolation.
 */
@Service
public class AdminReportService {
    private static final String UTF8_BOM = "\uFEFF";

    private final OperatingDayRepository operatingDays;
    private final BookingRepository bookings;
    private final SessionRepository sessions;
    private final RoomRepository rooms;
    private final QrLinkRepository qrLinks;
    private final ShiftRepository shifts;
    private final AccountRepository accounts;
    private final Clock clock;

    public record CsvExport(String filename, byte[] content) {}

    private record DateRange(LocalDate from, LocalDate to, LocalDate today, Instant now) {}

    public AdminReportService(
            OperatingDayRepository operatingDays,
            BookingRepository bookings,
            SessionRepository sessions,
            RoomRepository rooms,
            QrLinkRepository qrLinks,
            ShiftRepository shifts,
            AccountRepository accounts,
            Clock clock) {
        this.operatingDays = operatingDays;
        this.bookings = bookings;
        this.sessions = sessions;
        this.rooms = rooms;
        this.qrLinks = qrLinks;
        this.shifts = shifts;
        this.accounts = accounts;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> buildReport(AuthPrincipal caller, String fromRaw, String toRaw) {
        DateRange range = resolveRange(fromRaw, toRaw);
        ReportDataset data = loadDataset(caller, range);
        return assembleReportJson(caller, range, data);
    }

    @Transactional(readOnly = true)
    public CsvExport exportCsv(AuthPrincipal caller, String fromRaw, String toRaw) {
        DateRange range = resolveRange(fromRaw, toRaw);
        ReportDataset data = loadDataset(caller, range);
        Map<String, Object> summary = assembleReportJson(caller, range, data);

        StringBuilder sb = new StringBuilder(4096);
        sb.append(UTF8_BOM);

        // 1. Summary section
        appendRow(sb, "Section", "Metric", "Value");
        appendRow(sb, "Summary", "Studio", caller.studioName());
        appendRow(sb, "Summary", "Date Range (GMT+7)", range.from() + " to " + range.to());
        @SuppressWarnings("unchecked")
        Map<String, Object> bookingsMap = (Map<String, Object>) summary.get("bookings");
        @SuppressWarnings("unchecked")
        Map<String, Object> sessionsMap = (Map<String, Object>) summary.get("sessions");
        @SuppressWarnings("unchecked")
        Map<String, Object> ratingsMap = (Map<String, Object>) summary.get("ratings");

        appendRow(sb, "Summary", "Total Bookings", String.valueOf(bookingsMap.get("total")));
        appendRow(sb, "Summary", "Bookings With QR Link", String.valueOf(bookingsMap.get("withQrLink")));
        appendRow(sb, "Summary", "Multi-Session Bookings", String.valueOf(bookingsMap.get("multiSession")));
        appendRow(sb, "Summary", "Total Sessions", String.valueOf(sessionsMap.get("total")));
        appendRow(sb, "Summary", "Sessions Done", String.valueOf(sessionsMap.get("done")));
        appendRow(sb, "Summary", "Sessions Canceled", String.valueOf(sessionsMap.get("canceled")));
        appendRow(sb, "Summary", "Sessions No-Show", String.valueOf(sessionsMap.get("noShow")));
        appendRow(sb, "Summary", "Sessions Waiting", String.valueOf(sessionsMap.get("waiting")));
        appendRow(sb, "Summary", "Sessions On Air", String.valueOf(sessionsMap.get("onAir")));
        appendRow(sb, "Summary", "Sessions Wrap-Up Due (Remind)", String.valueOf(sessionsMap.get("remind")));
        appendRow(sb, "Summary", "Ratings Happy", String.valueOf(ratingsMap.get("happy")));
        appendRow(sb, "Summary", "Ratings Neutral", String.valueOf(ratingsMap.get("neutral")));
        appendRow(sb, "Summary", "Ratings Sad", String.valueOf(ratingsMap.get("sad")));
        appendRow(sb, "Summary", "Ratings Unrated", String.valueOf(ratingsMap.get("unrated")));

        sb.append("\r\n");

        // 2. Room Utilization
        appendRow(sb, "Room Utilization", "Room", "Status", "Total Sessions", "Done", "Canceled", "No-Show",
                "Waiting", "On Air", "Remind", "Completed Minutes");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> roomRows = (List<Map<String, Object>>) summary.get("rooms");
        for (Map<String, Object> r : roomRows) {
            appendRow(sb,
                    "Room",
                    String.valueOf(r.get("name")),
                    Boolean.TRUE.equals(r.get("archived")) ? "Archived" : "Active",
                    String.valueOf(r.get("totalSessions")),
                    String.valueOf(r.get("done")),
                    String.valueOf(r.get("canceled")),
                    String.valueOf(r.get("noShow")),
                    String.valueOf(r.get("waiting")),
                    String.valueOf(r.get("onAir")),
                    String.valueOf(r.get("remind")),
                    String.valueOf(r.get("completedMinutes")));
        }

        sb.append("\r\n");

        // 3. Staff Shift Hours
        appendRow(sb, "Staff Shift Hours", "Staff", "Role", "Days Worked", "Worked Minutes", "Worked Hours");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> staffRows = (List<Map<String, Object>>) summary.get("staffShifts");
        for (Map<String, Object> st : staffRows) {
            appendRow(sb,
                    "Shift",
                    String.valueOf(st.get("displayName")),
                    String.valueOf(st.get("role")),
                    String.valueOf(st.get("daysWorked")),
                    String.valueOf(st.get("workedMinutes")),
                    String.valueOf(st.get("workedHours")));
        }

        sb.append("\r\n");

        // 4. Bookings & Guest Feedback Detail
        appendRow(sb, "Bookings & Feedback", "Date", "Ticket", "Booking Source", "Guest Name", "Staff Note", "Rooms", "Statuses",
                "First Visit", "Source", "Social", "Rating", "Feedback");
        List<Booking> sortedBookings = new ArrayList<>(data.bookings);
        sortedBookings.sort(Comparator
                .comparing((Booking b) -> data.dayById.get(b.getOperatingDayId()).getDayDate())
                .thenComparingInt(Booking::getTicketNumber)
                .thenComparingLong(Booking::getId));

        for (Booking b : sortedBookings) {
            OperatingDay day = data.dayById.get(b.getOperatingDayId());
            List<Session> bSessions = data.sessionsByBooking.getOrDefault(b.getId(), List.of());
            QrLink qr = data.qrByBooking.get(b.getId());

            Set<String> roomNames = new LinkedHashSet<>();
            List<String> statusNames = new ArrayList<>(bSessions.size());
            for (Session s : bSessions) {
                Room room = data.roomById.get(s.getRoomId());
                if (room != null) {
                    roomNames.add(room.isActive() ? room.getName() : room.getName() + " (Archived)");
                }
                statusNames.add(GuestsDirectoryService.effectiveStatus(s, range.now()).name());
            }

            String firstVisitStr = qr == null || qr.getFirstVisit() == null
                    ? ""
                    : (qr.getFirstVisit() ? "Yes" : "No");

            appendRow(sb,
                    "Booking",
                    day.getDayDate().toString(),
                    "#" + b.getTicketNumber(),
                    b.getSource().name(),
                    b.getGuestName(),
                    b.getStaffNote() == null ? "" : b.getStaffNote(),
                    String.join("; ", roomNames),
                    String.join("; ", statusNames),
                    firstVisitStr,
                    qr != null && qr.getSource() != null ? qr.getSource() : "",
                    qr != null && qr.getSocial() != null ? qr.getSocial() : "",
                    qr != null && qr.getRating() != null ? qr.getRating() : "",
                    qr != null && qr.getFeedback() != null ? qr.getFeedback() : "");
        }

        String filename = range.from().equals(range.to())
                ? "favori-report-" + range.from() + ".csv"
                : "favori-report-" + range.from() + "_to_" + range.to() + ".csv";

        return new CsvExport(filename, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private DateRange resolveRange(String fromRaw, String toRaw) {
        Instant now = clock.instant();
        LocalDate today = now.atZone(ClockConfig.STUDIO_ZONE).toLocalDate();

        LocalDate from = GuestsDirectoryService.parseOptionalDate(fromRaw);
        LocalDate to = GuestsDirectoryService.parseOptionalDate(toRaw);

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
        return new DateRange(from, to, today, now);
    }

    private static final class ReportDataset {
        final List<OperatingDay> days;
        final Map<Long, OperatingDay> dayById;
        final List<Booking> bookings;
        final List<Session> sessions;
        final Map<Long, List<Session>> sessionsByBooking;
        final List<Room> studioRooms;
        final Map<Long, Room> roomById;
        final Map<Long, QrLink> qrByBooking;
        final List<Shift> shifts;
        final Map<Long, Account> accountById;

        ReportDataset(
                List<OperatingDay> days,
                Map<Long, OperatingDay> dayById,
                List<Booking> bookings,
                List<Session> sessions,
                Map<Long, List<Session>> sessionsByBooking,
                List<Room> studioRooms,
                Map<Long, Room> roomById,
                Map<Long, QrLink> qrByBooking,
                List<Shift> shifts,
                Map<Long, Account> accountById) {
            this.days = days;
            this.dayById = dayById;
            this.bookings = bookings;
            this.sessions = sessions;
            this.sessionsByBooking = sessionsByBooking;
            this.studioRooms = studioRooms;
            this.roomById = roomById;
            this.qrByBooking = qrByBooking;
            this.shifts = shifts;
            this.accountById = accountById;
        }
    }

    private ReportDataset loadDataset(AuthPrincipal caller, DateRange range) {
        long studioId = caller.studioId();
        List<OperatingDay> days = operatingDays.findByStudioIdAndDayDateBetweenOrderByDayDateAsc(
                studioId, range.from(), range.to());
        Map<Long, OperatingDay> dayById = new HashMap<>();
        List<Long> dayIds = new ArrayList<>(days.size());
        for (OperatingDay day : days) {
            dayById.put(day.getId(), day);
            dayIds.add(day.getId());
        }

        List<Room> studioRooms = rooms.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
        Map<Long, Room> roomById = new HashMap<>();
        for (Room r : studioRooms) {
            roomById.put(r.getId(), r);
        }

        Map<Long, Account> accountById = new HashMap<>();
        for (Account acc : accounts.findByStudioIdOrderByCreatedAtAscIdAsc(studioId)) {
            accountById.put(acc.getId(), acc);
        }

        List<Booking> studioBookings = dayIds.isEmpty()
                ? List.of()
                : bookings.findByStudioIdAndOperatingDayIdInOrderByCreatedAtDescIdDesc(studioId, dayIds);

        List<Session> studioSessions = dayIds.isEmpty()
                ? List.of()
                : sessions.findByStudioIdAndOperatingDayIdInOrderByScheduledStartAscSequenceOrderAscIdAsc(
                        studioId, dayIds);

        Map<Long, List<Session>> sessionsByBooking = new HashMap<>();
        for (Session s : studioSessions) {
            sessionsByBooking.computeIfAbsent(s.getBookingId(), k -> new ArrayList<>()).add(s);
        }
        for (List<Session> list : sessionsByBooking.values()) {
            list.sort(Comparator.comparingInt(Session::getSequenceOrder).thenComparingLong(Session::getId));
        }

        Map<Long, QrLink> qrByBooking = new HashMap<>();
        if (!studioBookings.isEmpty()) {
            List<Long> bookingIds = studioBookings.stream().map(Booking::getId).toList();
            for (QrLink qr : qrLinks.findByBookingIdIn(bookingIds)) {
                if (studioId == qr.getStudioId()) {
                    qrByBooking.put(qr.getBookingId(), qr);
                }
            }
        }

        List<Shift> studioShifts = dayIds.isEmpty()
                ? List.of()
                : shifts.findByStudioIdAndOperatingDayIdInOrderByRecordedAtAscIdAsc(studioId, dayIds);

        return new ReportDataset(
                days, dayById, studioBookings, studioSessions, sessionsByBooking,
                studioRooms, roomById, qrByBooking, studioShifts, accountById);
    }

    private Map<String, Object> assembleReportJson(AuthPrincipal caller, DateRange range, ReportDataset data) {
        int totalBookings = data.bookings.size();
        int withQrLink = 0;
        int multiSession = 0;

        int happy = 0;
        int neutral = 0;
        int sad = 0;
        int firstVisitYes = 0;
        int firstVisitNo = 0;
        int firstVisitUnknown = 0;
        Map<String, Integer> sourceCounts = new HashMap<>();
        Map<String, Integer> socialCounts = new HashMap<>();
        Map<String, Integer> bookingSourceCounts = new LinkedHashMap<>();
        bookingSourceCounts.put("STAFF", 0);
        bookingSourceCounts.put("BOOKING_LINK", 0);

        for (Booking b : data.bookings) {
            bookingSourceCounts.merge(b.getSource().name(), 1, Integer::sum);
            List<Session> bSessions = data.sessionsByBooking.getOrDefault(b.getId(), List.of());
            if (bSessions.size() > 1) multiSession++;
            QrLink qr = data.qrByBooking.get(b.getId());
            if (qr != null) {
                withQrLink++;
                if (qr.getRating() != null) {
                    switch (qr.getRating().trim().toLowerCase(Locale.ROOT)) {
                        case "happy" -> happy++;
                        case "neutral" -> neutral++;
                        case "sad" -> sad++;
                        default -> { /* ignore unknown */ }
                    }
                }
                if (Boolean.TRUE.equals(qr.getFirstVisit())) {
                    firstVisitYes++;
                } else if (Boolean.FALSE.equals(qr.getFirstVisit())) {
                    firstVisitNo++;
                } else {
                    firstVisitUnknown++;
                }
                if (qr.getSource() != null && !qr.getSource().isBlank()) {
                    sourceCounts.merge(qr.getSource().trim(), 1, Integer::sum);
                }
                if (qr.getSocial() != null && !qr.getSocial().isBlank()) {
                    socialCounts.merge(qr.getSocial().trim(), 1, Integer::sum);
                }
            } else {
                firstVisitUnknown++;
            }
        }
        int ratedTotal = happy + neutral + sad;
        int unrated = Math.max(0, totalBookings - ratedTotal);

        // Session breakdown + per-Room utilization + per-Day breakdown
        int totalSessions = data.sessions.size();
        int done = 0;
        int canceled = 0;
        int noShow = 0;
        int waiting = 0;
        int onAir = 0;
        int remind = 0;

        Map<Long, RoomMetrics> roomMetricsById = new LinkedHashMap<>();
        for (Room r : data.studioRooms) {
            roomMetricsById.put(r.getId(), new RoomMetrics(r));
        }

        Map<Long, DayMetrics> dayMetricsById = new LinkedHashMap<>();
        for (OperatingDay day : data.days) {
            dayMetricsById.put(day.getId(), new DayMetrics(day.getDayDate()));
        }
        for (Booking b : data.bookings) {
            DayMetrics dm = dayMetricsById.get(b.getOperatingDayId());
            if (dm != null) dm.bookings++;
        }

        for (Session s : data.sessions) {
            SessionStatus st = GuestsDirectoryService.effectiveStatus(s, range.now());
            switch (st) {
                case DONE -> done++;
                case CANCELED -> canceled++;
                case NO_SHOW -> noShow++;
                case WAITING -> waiting++;
                case ON_AIR -> onAir++;
                case REMIND -> remind++;
            }

            RoomMetrics rm = roomMetricsById.computeIfAbsent(
                    s.getRoomId(),
                    id -> new RoomMetrics(id, "Room #" + id, true, ""));
            rm.record(st, s.getDurationMinutes());

            DayMetrics dm = dayMetricsById.get(s.getOperatingDayId());
            if (dm != null) {
                dm.sessionsTotal++;
                if (st == SessionStatus.DONE) dm.done++;
                else if (st == SessionStatus.CANCELED) dm.canceled++;
                else if (st == SessionStatus.NO_SHOW) dm.noShow++;
            }
        }

        List<Map<String, Object>> roomsList = new ArrayList<>();
        for (RoomMetrics rm : roomMetricsById.values()) {
            // Keep ALL active Rooms, plus archived Rooms that have historical Sessions in range
            if (!rm.archived || rm.totalSessions > 0) {
                roomsList.add(rm.toMap());
            }
        }

        // Real Staff shift hours computed from IN/OUT pairs per (operatingDayId, staffKey)
        // Preserves shift history after an Account is deleted via staffDisplayName snapshot.
        Map<String, StaffShiftAgg> staffAggByKey = new HashMap<>();
        Map<Long, Map<String, List<Shift>>> shiftsByDayAndKey = new HashMap<>();
        for (Shift sh : data.shifts) {
            shiftsByDayAndKey
                    .computeIfAbsent(sh.getOperatingDayId(), k -> new HashMap<>())
                    .computeIfAbsent(shiftStaffKey(sh), k -> new ArrayList<>())
                    .add(sh);
        }

        for (Map.Entry<Long, Map<String, List<Shift>>> dayEntry : shiftsByDayAndKey.entrySet()) {
            OperatingDay day = data.dayById.get(dayEntry.getKey());
            boolean isToday = day != null && day.getDayDate().equals(range.today());
            DayMetrics dm = dayMetricsById.get(dayEntry.getKey());

            for (Map.Entry<String, List<Shift>> accEntry : dayEntry.getValue().entrySet()) {
                String staffKey = accEntry.getKey();
                List<Shift> events = accEntry.getValue();
                events.sort(Comparator.comparing(Shift::getRecordedAt).thenComparingLong(Shift::getId));

                Shift sample = events.get(0);
                Long accId = sample.getAccountId();
                Account account = accId != null ? data.accountById.get(accId) : null;
                String snapshotName = events.stream()
                        .map(Shift::getStaffDisplayName)
                        .filter(n -> n != null && !n.isBlank())
                        .findFirst()
                        .orElse(null);

                StaffShiftAgg agg = staffAggByKey.computeIfAbsent(
                        staffKey, k -> new StaffShiftAgg(accId, account, snapshotName));
                agg.shiftEventsCount += events.size();

                Instant openIn = null;
                boolean hadInThisDay = false;
                long daySeconds = 0L;
                Shift lastEvent = null;

                for (Shift ev : events) {
                    lastEvent = ev;
                    if (ev.getAction() == ShiftAction.IN) {
                        hadInThisDay = true;
                        if (openIn == null) {
                            openIn = ev.getRecordedAt();
                        }
                    } else if (ev.getAction() == ShiftAction.OUT) {
                        if (openIn != null && !ev.getRecordedAt().isBefore(openIn)) {
                            daySeconds += Duration.between(openIn, ev.getRecordedAt()).getSeconds();
                        }
                        openIn = null;
                    }
                }

                if (openIn != null && isToday && account != null && !range.now().isBefore(openIn)) {
                    daySeconds += Duration.between(openIn, range.now()).getSeconds();
                }

                if (hadInThisDay && day != null) {
                    agg.daysWorked.add(day.getDayDate());
                }
                if (isToday && account != null && lastEvent != null && lastEvent.getAction() == ShiftAction.IN) {
                    agg.currentlyOnDuty = true;
                }

                agg.workedSeconds += daySeconds;
                if (dm != null) {
                    dm.workedSeconds += daySeconds;
                }
            }
        }

        List<StaffShiftAgg> staffAggs = new ArrayList<>(staffAggByKey.values());
        staffAggs.sort(Comparator
                .comparingLong((StaffShiftAgg a) -> a.workedSeconds).reversed()
                .thenComparing(a -> a.displayName, String.CASE_INSENSITIVE_ORDER));

        List<Map<String, Object>> staffShiftsList = new ArrayList<>(staffAggs.size());
        for (StaffShiftAgg agg : staffAggs) {
            staffShiftsList.add(agg.toMap());
        }

        List<Map<String, Object>> dailyList = new ArrayList<>(dayMetricsById.size());
        for (DayMetrics dm : dayMetricsById.values()) {
            dailyList.add(dm.toMap());
        }

        Map<String, Object> bookingsSummary = new LinkedHashMap<>();
        bookingsSummary.put("total", totalBookings);
        bookingsSummary.put("withQrLink", withQrLink);
        bookingsSummary.put("multiSession", multiSession);
        bookingsSummary.put("staffCount", bookingSourceCounts.getOrDefault("STAFF", 0));
        bookingsSummary.put("bookingLinkCount", bookingSourceCounts.getOrDefault("BOOKING_LINK", 0));

        Map<String, Object> sessionsSummary = new LinkedHashMap<>();
        sessionsSummary.put("total", totalSessions);
        sessionsSummary.put("done", done);
        sessionsSummary.put("canceled", canceled);
        sessionsSummary.put("noShow", noShow);
        sessionsSummary.put("waiting", waiting);
        sessionsSummary.put("onAir", onAir);
        sessionsSummary.put("remind", remind);
        sessionsSummary.put("completionRate", totalSessions > 0 ? Math.round(done * 100.0 / totalSessions) : 0);

        Map<String, Object> ratingsSummary = new LinkedHashMap<>();
        ratingsSummary.put("happy", happy);
        ratingsSummary.put("neutral", neutral);
        ratingsSummary.put("sad", sad);
        ratingsSummary.put("unrated", unrated);
        ratingsSummary.put("ratedTotal", ratedTotal);

        Map<String, Object> firstVisitSummary = new LinkedHashMap<>();
        firstVisitSummary.put("yes", firstVisitYes);
        firstVisitSummary.put("no", firstVisitNo);
        firstVisitSummary.put("unknown", firstVisitUnknown);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", range.from().toString());
        out.put("to", range.to().toString());
        out.put("today", range.today().toString());
        out.put("timezone", ClockConfig.STUDIO_ZONE.getId());
        out.put("serverNow", range.now().toString());
        out.put("studioName", caller.studioName());
        out.put("bookings", bookingsSummary);
        out.put("bookingSources", sortedCountEntries(bookingSourceCounts));
        out.put("sessions", sessionsSummary);
        out.put("rooms", roomsList);
        out.put("ratings", ratingsSummary);
        out.put("sources", sortedCountEntries(sourceCounts));
        out.put("socials", sortedCountEntries(socialCounts));
        out.put("firstVisit", firstVisitSummary);
        out.put("staffShifts", staffShiftsList);
        out.put("dailyBreakdown", dailyList);
        return out;
    }

    private static List<Map<String, Object>> sortedCountEntries(Map<String, Integer> counts) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(counts.entrySet());
        entries.sort(Comparator
                .comparingInt((Map.Entry<String, Integer> e) -> e.getValue()).reversed()
                .thenComparing(Map.Entry::getKey, String.CASE_INSENSITIVE_ORDER));
        List<Map<String, Object>> out = new ArrayList<>(entries.size());
        for (Map.Entry<String, Integer> e : entries) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", e.getKey());
            row.put("count", e.getValue());
            out.add(row);
        }
        return out;
    }

    private static void appendRow(StringBuilder sb, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(escapeCsvCell(cells[i]));
        }
        sb.append("\r\n");
    }

    /**
     * RFC-4180 CSV escaping with spreadsheet formula-injection neutralization (=, +, -, @, tab, CR).
     */
    static String escapeCsvCell(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String value = raw;
        boolean formulaNeutralized = false;
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            value = "'" + value;
            formulaNeutralized = true;
        }
        boolean needsQuotes = formulaNeutralized
                || value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0
                || Character.isWhitespace(value.charAt(0))
                || Character.isWhitespace(value.charAt(value.length() - 1));
        if (!needsQuotes) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static final class RoomMetrics {
        final long roomId;
        final String name;
        final boolean archived;
        final String backdropTheme;
        int totalSessions;
        int done;
        int canceled;
        int noShow;
        int waiting;
        int onAir;
        int remind;
        int completedMinutes;
        int scheduledMinutes;

        RoomMetrics(Room room) {
            this(room.getId(), room.getName(), !room.isActive(),
                    room.getBackdropTheme() == null ? "" : room.getBackdropTheme());
        }

        RoomMetrics(long roomId, String name, boolean archived, String backdropTheme) {
            this.roomId = roomId;
            this.name = name;
            this.archived = archived;
            this.backdropTheme = backdropTheme;
        }

        void record(SessionStatus status, int durationMinutes) {
            totalSessions++;
            scheduledMinutes += durationMinutes;
            switch (status) {
                case DONE -> {
                    done++;
                    completedMinutes += durationMinutes;
                }
                case CANCELED -> canceled++;
                case NO_SHOW -> noShow++;
                case WAITING -> waiting++;
                case ON_AIR -> onAir++;
                case REMIND -> remind++;
            }
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roomId", roomId);
            m.put("name", name);
            m.put("archived", archived);
            m.put("backdropTheme", backdropTheme);
            m.put("totalSessions", totalSessions);
            m.put("done", done);
            m.put("canceled", canceled);
            m.put("noShow", noShow);
            m.put("waiting", waiting);
            m.put("onAir", onAir);
            m.put("remind", remind);
            m.put("completedMinutes", completedMinutes);
            m.put("scheduledMinutes", scheduledMinutes);
            return m;
        }
    }

    private static String shiftStaffKey(Shift sh) {
        if (sh.getAccountId() != null) {
            return "acc:" + sh.getAccountId();
        }
        String name = sh.getStaffDisplayName() != null ? sh.getStaffDisplayName().trim() : "";
        return "former:" + name.toLowerCase(Locale.ROOT);
    }

    private static final class StaffShiftAgg {
        final Long accountId;
        final String displayName;
        final String role;
        final boolean active;
        final Set<LocalDate> daysWorked = new HashSet<>();
        int shiftEventsCount;
        long workedSeconds;
        boolean currentlyOnDuty;

        StaffShiftAgg(Long accountId, Account account, String snapshotDisplayName) {
            this.accountId = accountId;
            if (account != null) {
                this.displayName = account.getDisplayName();
            } else if (snapshotDisplayName != null && !snapshotDisplayName.isBlank()) {
                this.displayName = snapshotDisplayName;
            } else {
                this.displayName = accountId != null ? ("Account #" + accountId) : "Former Staff";
            }
            this.role = account != null ? account.getRole().name() : "STAFF";
            this.active = account != null && account.isActive();
        }

        Map<String, Object> toMap() {
            long workedMinutes = workedSeconds / 60L;
            double workedHours = Math.round((workedMinutes / 60.0) * 100.0) / 100.0;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("accountId", accountId);
            m.put("displayName", displayName);
            m.put("role", role);
            m.put("active", active);
            m.put("daysWorked", daysWorked.size());
            m.put("shiftEventsCount", shiftEventsCount);
            m.put("workedMinutes", workedMinutes);
            m.put("workedHours", workedHours);
            m.put("currentlyOnDuty", currentlyOnDuty);
            return m;
        }
    }

    private static final class DayMetrics {
        final LocalDate dayDate;
        int bookings;
        int sessionsTotal;
        int done;
        int canceled;
        int noShow;
        long workedSeconds;

        DayMetrics(LocalDate dayDate) {
            this.dayDate = dayDate;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("dayDate", dayDate.toString());
            m.put("bookings", bookings);
            m.put("sessionsTotal", sessionsTotal);
            m.put("done", done);
            m.put("canceled", canceled);
            m.put("noShow", noShow);
            m.put("workedMinutes", workedSeconds / 60L);
            return m;
        }
    }
}
