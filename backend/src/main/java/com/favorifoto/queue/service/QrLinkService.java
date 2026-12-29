package com.favorifoto.queue.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.domain.scheduler.RoomScheduler;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.WaitRange;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.QrLink;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.QrLinkRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.repo.StudioRepository;
import com.favorifoto.queue.service.RoomQueueBridge.RoomEvaluation;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reusable Booking QR Link issuance & public Guest queue view/mutation service (ADR-0001 & ADR-0002).
 */
@Service
public class QrLinkService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    private static final Set<String> VALID_RATINGS = Set.of("sad", "neutral", "happy");
    private static final Set<SessionStatus> LIVE_IN_ROOM = EnumSet.of(SessionStatus.ON_AIR, SessionStatus.REMIND);

    private final QrLinkRepository qrLinkRepo;
    private final BookingRepository bookingRepo;
    private final SessionRepository sessionRepo;
    private final RoomRepository roomRepo;
    private final OperatingDayRepository operatingDayRepo;
    private final StudioRepository studioRepo;
    private final QueueBoardService queueBoard;
    private final QueueSweepService queueSweep;
    private final RoomThemeService roomThemes;
    private final RoomQueueBridge queueBridge;
    private final Clock clock;

    public record QrLinkIssuance(
            String token,
            long bookingId,
            int ticketNumber,
            String guestName,
            Instant expiresAt,
            boolean created) {}

    public QrLinkService(
            QrLinkRepository qrLinkRepo,
            BookingRepository bookingRepo,
            SessionRepository sessionRepo,
            RoomRepository roomRepo,
            OperatingDayRepository operatingDayRepo,
            StudioRepository studioRepo,
            QueueBoardService queueBoard,
            QueueSweepService queueSweep,
            RoomThemeService roomThemes,
            RoomQueueBridge queueBridge,
            Clock clock) {
        this.qrLinkRepo = qrLinkRepo;
        this.bookingRepo = bookingRepo;
        this.sessionRepo = sessionRepo;
        this.roomRepo = roomRepo;
        this.operatingDayRepo = operatingDayRepo;
        this.studioRepo = studioRepo;
        this.queueBoard = queueBoard;
        this.queueSweep = queueSweep;
        this.roomThemes = roomThemes;
        this.queueBridge = queueBridge;
        this.clock = clock;
    }

    /**
     * Returns the existing persistent QR Link for a Studio's Booking, or creates one once.
     * Never mints duplicate rows for the same Booking.
     */
    @Transactional
    public QrLinkIssuance getOrCreateForBooking(long studioId, long bookingId) {
        Booking booking = bookingRepo.findByIdAndStudioId(bookingId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND",
                        "Không tìm thấy Lượt đặt trong Studio này"));

        QrLink existing = qrLinkRepo.findByBookingIdAndStudioId(booking.getId(), studioId).orElse(null);
        if (existing != null) {
            return new QrLinkIssuance(
                    existing.getToken(),
                    booking.getId(),
                    booking.getTicketNumber(),
                    booking.getGuestName(),
                    existing.getExpiresAt(),
                    false);
        }

        OperatingDay day = operatingDayRepo.findById(booking.getOperatingDayId()).orElse(null);
        List<Session> sessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(booking.getId());
        Instant now = Instant.now(clock);
        Instant expiresAt = QrLinkExpirationCalculator.computeExpiresAt(day, sessions, now);

        QrLink link = new QrLink();
        link.setToken(PublicTokens.urlToken());
        link.setBookingId(booking.getId());
        link.setStudioId(studioId);
        link.setExpiresAt(expiresAt);
        link.setCreatedAt(now);

        try {
            link = qrLinkRepo.saveAndFlush(link);
            return new QrLinkIssuance(
                    link.getToken(),
                    booking.getId(),
                    booking.getTicketNumber(),
                    booking.getGuestName(),
                    link.getExpiresAt(),
                    true);
        } catch (DataIntegrityViolationException race) {
            QrLink winner = qrLinkRepo.findByBookingIdAndStudioId(booking.getId(), studioId)
                    .orElseThrow(() -> race);
            return new QrLinkIssuance(
                    winner.getToken(),
                    booking.getId(),
                    booking.getTicketNumber(),
                    booking.getGuestName(),
                    winner.getExpiresAt(),
                    false);
        }
    }

    /**
     * Public Guest live queue view resolved strictly from qr_link, scoped to qr_link.studio_id.
     * Runs the ON_AIR -> REMIND sweep for the Studio's OperatingDay before computing itinerary status.
     * Exposes ZERO other guests' names, ZERO staffNote, and ZERO cross-studio data.
     */
    @Transactional
    public Map<String, Object> getGuestView(String token) {
        Instant now = Instant.now(clock);
        QrLink qrLink = requireActiveQrLink(token, now);

        Booking booking = bookingRepo.findByIdAndStudioId(qrLink.getBookingId(), qrLink.getStudioId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "QR_LINK_NOT_FOUND",
                        "Không tìm thấy Liên kết QR này"));

        OperatingDay day = operatingDayRepo.findById(booking.getOperatingDayId())
                .filter(d -> d.getStudioId().equals(qrLink.getStudioId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "QR_LINK_NOT_FOUND",
                        "Không tìm thấy Liên kết QR này"));

        // Ensure ON_AIR -> REMIND and 1-hour auto-cancel sweeps are up-to-date even without Staff polling /api/board
        day = queueBoard.sweepExpiredOnAirSessions(qrLink.getStudioId(), day, now);
        day = queueSweep.sweepStudioDay(qrLink.getStudioId(), day, now, false);

        Studio studio = studioRepo.findById(qrLink.getStudioId()).orElse(null);
        String studioName = studio != null ? studio.getName() : "Favori Foto";

        List<Session> bookingSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(booking.getId());
        Set<Long> relevantRoomIds = new HashSet<>();
        for (Session s : bookingSessions) {
            relevantRoomIds.add(s.getRoomId());
        }

        Map<Long, Room> roomsById = new HashMap<>();
        for (Room r : roomRepo.findByStudioIdOrderByDisplayOrderAscIdAsc(qrLink.getStudioId())) {
            if (relevantRoomIds.contains(r.getId())) {
                roomsById.put(r.getId(), r);
            }
        }

        // Load all Sessions for this OperatingDay (including DONE so active Changeover buffers are respected)
        List<Session> dayAll = sessionRepo
                .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                        qrLink.getStudioId(), day.getId());
        Map<Long, List<Session>> activeByRoom = new HashMap<>();
        for (Session s : dayAll) {
            if (s.getStatus().isActive() && relevantRoomIds.contains(s.getRoomId())) {
                activeByRoom.computeIfAbsent(s.getRoomId(), k -> new ArrayList<>()).add(s);
            }
        }
        Map<Long, Booking> dayBookingsById = new HashMap<>();
        for (Booking b : bookingRepo.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(
                qrLink.getStudioId(), day.getId())) {
            dayBookingsById.put(b.getId(), b);
        }
        Map<Long, RoomEvaluation> evalByRoom = new HashMap<>();
        for (Long rid : relevantRoomIds) {
            Room r = roomsById.get(rid);
            if (r != null) {
                evalByRoom.put(rid, queueBridge.evaluateRoom(studio, day, r, dayBookingsById, dayAll, now));
            }
        }

        LocalDate dayDate = day.getDayDate();
        List<Map<String, Object>> sessionViews = new ArrayList<>(bookingSessions.size());
        for (Session s : bookingSessions) {
            Room room = roomsById.get(s.getRoomId());
            QueueEstimate est = computeQueueEstimate(
                    s, activeByRoom.getOrDefault(s.getRoomId(), List.of()), dayDate, now);
            RoomEvaluation eval = evalByRoom.get(s.getRoomId());
            WaitRange waitRange = (s.getStatus() == SessionStatus.WAITING && eval != null)
                    ? RoomScheduler.waitEstimateFromTimelines(
                            s.getId(), eval.state().nowMinute(), eval.typicalTimeline(), eval.safeTimeline())
                    : new WaitRange(0, 0);
            int turnsAhead = est.turnsAhead();
            if (s.getStatus() == SessionStatus.WAITING && eval != null) {
                int simIdx = -1;
                var simStarts = eval.typicalTimeline().starts();
                for (int i = 0; i < simStarts.size(); i++) {
                    if (simStarts.get(i).sessionId() == s.getId()) {
                        simIdx = i;
                        break;
                    }
                }
                if (simIdx >= 0) {
                    turnsAhead = simIdx + (eval.state().occupied().isOccupied() ? 1 : 0);
                }
            }

            int endMin = s.getScheduledStart().getHour() * 60 + s.getScheduledStart().getMinute() + s.getDurationMinutes();
            Map<String, Object> sv = new LinkedHashMap<>();
            sv.put("id", s.getId());
            sv.put("sequenceOrder", s.getSequenceOrder());
            sv.put("roomId", s.getRoomId());
            sv.put("roomName", room != null ? room.getName() : "");
            sv.put("roomDescription", room != null ? room.getDescription() : "");
            sv.put("roomBackdropTheme", room != null ? room.getBackdropTheme() : "");
            sv.put("themeName", s.getThemeName());
            sv.put("themePreviewUrl", s.getThemeId() == null ? null
                    : roomThemes.previewUrl(qrLink.getStudioId(), s.getThemeId()));
            sv.put("shootCount", s.getShootCount());
            sv.put("scheduledStart", HHMM.format(s.getScheduledStart()));
            sv.put("scheduledEnd", formatMinutes(endMin));
            sv.put("durationMinutes", s.getDurationMinutes());
            sv.put("status", s.getStatus().name());
            sv.put("calledAt", s.getCalledAt() != null ? s.getCalledAt().toString() : null);
            sv.put("isCalled", s.getStatus() == SessionStatus.WAITING && s.getCalledAt() != null);
            sv.put("startedAt", s.getStartedAt() != null ? s.getStartedAt().toString() : null);
            sv.put("finishedAt", s.getFinishedAt() != null ? s.getFinishedAt().toString() : null);
            sv.put("queuePosition", turnsAhead);
            sv.put("estimatedWaitMinutes", est.estimatedWaitMinutes());
            sv.put("waitRangeMin", waitRange.minMinutes());
            sv.put("waitRangeMax", waitRange.maxMinutes());
            sessionViews.add(sv);
        }

        SessionStatus overallStatus = computeOverallStatus(bookingSessions);
        Long activeSessionId = pickActiveSessionId(bookingSessions);
        boolean allSessionsFinished = !bookingSessions.isEmpty()
                && bookingSessions.stream().noneMatch(s -> s.getStatus().isActive())
                && bookingSessions.stream().anyMatch(s -> s.getStatus() == SessionStatus.DONE);

        Map<String, Object> bookingView = new LinkedHashMap<>();
        bookingView.put("id", booking.getId());
        bookingView.put("ticketNumber", booking.getTicketNumber());
        bookingView.put("guestName", booking.getGuestName());
        bookingView.put("type", booking.getType().name());
        bookingView.put("arrived", booking.getArrivedAt() != null);
        bookingView.put("arrivedAt", booking.getArrivedAt() != null ? booking.getArrivedAt().toString() : null);
        bookingView.put("arrivalWindowMinutes", studio != null ? studio.getArrivalWindowMinutes() : 5);
        bookingView.put("overallStatus", overallStatus.name());
        bookingView.put("activeSessionId", activeSessionId);
        bookingView.put("allSessionsFinished", allSessionsFinished);
        bookingView.put("packageName", booking.getPackageName());
        bookingView.put("priceVnd", booking.getPriceVnd());
        bookingView.put("paymentStatus", booking.getPaymentStatus().name());
        bookingView.put("sessions", sessionViews);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", qrLink.getToken());
        out.put("studioName", studioName);
        out.put("dayDate", dayDate.toString());
        out.put("serverNow", now.toString());
        out.put("expiresAt", qrLink.getExpiresAt().toString());
        out.put("booking", bookingView);
        out.put("survey", toSurveyView(qrLink));
        out.put("rating", qrLink.getRating());
        out.put("feedback", qrLink.getFeedback() == null ? "" : qrLink.getFeedback());
        out.put("feedbackSubmitted", qrLink.isFeedbackSubmitted());
        return out;
    }

    /**
     * Public Guest mutation for profile (waiting survey), rating (sad|neutral|happy), or feedback (clearable, <=1000 chars).
     * Returns 404 for unknown tokens and 410 Gone once now > expires_at.
     */
    @Transactional
    public Map<String, Object> updateGuestSubmission(String token, String action, JsonNode body) {
        Instant now = Instant.now(clock);
        QrLink qrLink = requireActiveQrLink(token, now);

        switch (action) {
            case "profile" -> {
                JsonNode p = body != null && body.has("profile") && body.get("profile").isObject()
                        ? body.get("profile")
                        : body;
                if (p == null || !p.isObject()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY",
                            "Thông tin khảo sát không hợp lệ");
                }
                if (p.has("name")) {
                    qrLink.setProfileName(clipNullable(p.path("name").asText(null), 120));
                }
                if (p.has("firstVisit")) {
                    qrLink.setFirstVisit(p.get("firstVisit").isBoolean() ? p.get("firstVisit").asBoolean() : null);
                }
                if (p.has("source")) {
                    qrLink.setSource(clipNullable(p.path("source").asText(null), 100));
                }
                if (p.has("social")) {
                    qrLink.setSocial(clipNullable(p.path("social").asText(null), 100));
                }
                qrLinkRepo.saveAndFlush(qrLink);
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("survey", toSurveyView(qrLink));
                return out;
            }
            case "rating" -> {
                String rating = body != null && body.path("rating").isTextual()
                        ? body.get("rating").asText().trim()
                        : "";
                if (!VALID_RATINGS.contains(rating)) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RATING",
                            "Đánh giá không hợp lệ");
                }
                qrLink.setRating(rating);
                qrLinkRepo.saveAndFlush(qrLink);
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("rating", rating);
                return out;
            }
            case "feedback" -> {
                JsonNode f = body != null ? body.get("feedback") : null;
                if (f == null || !f.isTextual() || f.asText().length() > 1000) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FEEDBACK",
                            "Góp ý không hợp lệ (tối đa 1000 ký tự)");
                }
                String cleaned = f.asText().trim();
                qrLink.setFeedback(cleaned);
                qrLink.setFeedbackSubmitted(true);
                qrLinkRepo.saveAndFlush(qrLink);
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("feedback", cleaned);
                out.put("feedbackSubmitted", true);
                return out;
            }
            default -> throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                    "Không tìm thấy API này");
        }
    }

    private QrLink requireActiveQrLink(String token, Instant now) {
        if (token == null || token.isBlank()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "QR_LINK_NOT_FOUND",
                    "Không tìm thấy Liên kết QR này");
        }
        QrLink qrLink = qrLinkRepo.findById(token)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "QR_LINK_NOT_FOUND",
                        "Không tìm thấy Liên kết QR này"));
        if (now.isAfter(qrLink.getExpiresAt())) {
            List<Session> bookingSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(
                    qrLink.getBookingId());
            boolean hasActiveSession = bookingSessions.stream().anyMatch(s -> s.getStatus().isActive());
            if (!hasActiveSession) {
                throw new ApiException(HttpStatus.GONE, "QR_LINK_EXPIRED",
                        "Liên kết QR đã hết hạn sau 3 giờ kể từ khi hoàn tất buổi chụp");
            }
        }
        return qrLink;
    }

    private record QueueEstimate(int turnsAhead, int estimatedWaitMinutes) {}

    private static QueueEstimate computeQueueEstimate(
            Session target, List<Session> roomActiveSessions, LocalDate dayDate, Instant now) {
        if (target.getStatus() != SessionStatus.WAITING) {
            return new QueueEstimate(0, 0);
        }

        int turnsAhead = 0;
        long aheadSeconds = 0;
        for (Session other : roomActiveSessions) {
            if (other.getId().equals(target.getId())) continue;
            if (LIVE_IN_ROOM.contains(other.getStatus())) {
                turnsAhead++;
                if (other.getStatus() == SessionStatus.ON_AIR && other.getStartedAt() != null) {
                    Instant otherEnd = other.getStartedAt().plus(Duration.ofMinutes(other.getDurationMinutes()));
                    long remainingSec = Duration.between(now, otherEnd).getSeconds();
                    aheadSeconds += Math.max(60L, remainingSec);
                } else {
                    // REMIND: wrapping up shortly (~1 min estimate)
                    aheadSeconds += 60L;
                }
            } else if (other.getStatus() == SessionStatus.WAITING) {
                boolean earlier = other.getScheduledStart().isBefore(target.getScheduledStart())
                        || (other.getScheduledStart().equals(target.getScheduledStart())
                                && other.getId() < target.getId());
                if (earlier) {
                    turnsAhead++;
                    aheadSeconds += other.getDurationMinutes() * 60L;
                }
            }
        }

        Instant scheduledStart = QrLinkExpirationCalculator.scheduledStartInstant(dayDate, target);
        long untilScheduledSec = Math.max(0L, Duration.between(now, scheduledStart).getSeconds());
        long waitSec = Math.max(aheadSeconds, untilScheduledSec);
        int waitMinutes = waitSec <= 0 ? 0 : (int) Math.ceil(waitSec / 60.0);
        return new QueueEstimate(turnsAhead, waitMinutes);
    }

    private static SessionStatus computeOverallStatus(List<Session> sessions) {
        if (sessions.isEmpty()) return SessionStatus.CANCELED;
        if (sessions.stream().anyMatch(s -> s.getStatus() == SessionStatus.ON_AIR)) return SessionStatus.ON_AIR;
        if (sessions.stream().anyMatch(s -> s.getStatus() == SessionStatus.REMIND)) return SessionStatus.REMIND;
        if (sessions.stream().anyMatch(s -> s.getStatus() == SessionStatus.WAITING)) return SessionStatus.WAITING;
        if (sessions.stream().anyMatch(s -> s.getStatus() == SessionStatus.DONE)) return SessionStatus.DONE;
        if (sessions.stream().anyMatch(s -> s.getStatus() == SessionStatus.NO_SHOW)) return SessionStatus.NO_SHOW;
        return SessionStatus.CANCELED;
    }

    private static Long pickActiveSessionId(List<Session> sessions) {
        if (sessions.isEmpty()) return null;
        return sessions.stream()
                .filter(s -> LIVE_IN_ROOM.contains(s.getStatus()))
                .findFirst()
                .or(() -> sessions.stream()
                        .filter(s -> s.getStatus() == SessionStatus.WAITING)
                        .min(Comparator.comparingInt(Session::getSequenceOrder)
                                .thenComparing(Session::getScheduledStart)
                                .thenComparing(Session::getId)))
                .or(() -> sessions.stream()
                        .filter(s -> s.getStatus() == SessionStatus.DONE)
                        .reduce((first, second) -> second))
                .map(Session::getId)
                .orElse(sessions.get(sessions.size() - 1).getId());
    }

    private static Map<String, Object> toSurveyView(QrLink qrLink) {
        boolean submitted = hasText(qrLink.getProfileName())
                || qrLink.getFirstVisit() != null
                || hasText(qrLink.getSource())
                || hasText(qrLink.getSocial());
        Map<String, Object> survey = new LinkedHashMap<>();
        survey.put("name", qrLink.getProfileName());
        survey.put("firstVisit", qrLink.getFirstVisit());
        survey.put("source", qrLink.getSource());
        survey.put("social", qrLink.getSocial());
        survey.put("submitted", submitted);
        return survey;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String clipNullable(String v, int max) {
        if (v == null) return null;
        String trimmed = v.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    private static String formatMinutes(int totalMinutes) {
        int h = totalMinutes / 60;
        int m = totalMinutes % 60;
        return String.format("%02d:%02d", h, m);
    }
}
