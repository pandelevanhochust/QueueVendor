package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.domain.scheduler.RoomScheduler;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.FixedReservation;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.BookingCheckout;
import com.favorifoto.queue.entity.BookingPackage;
import com.favorifoto.queue.entity.BookingSource;
import com.favorifoto.queue.entity.BookingType;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.PaymentStatus;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.BookingCheckoutRepository;
import com.favorifoto.queue.repo.BookingPackageRepository;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.RoomRepository;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Self-booking through a Studio's public Booking Link (ADR-0004). Produces the same Booking that Staff create.
 * With online payment on, the slot is first held by a Checkout and becomes a Booking once the Guest reports the
 * transfer. Public views never contain other Guests' names or phone numbers.
 */
@Service
public class GuestBookingService {
    /** The next half hour stays free for people already at the shop. */
    static final int LEAD_MINUTES = 30;
    /** Suggested slots start a little later than the limit, so one does not expire while the Guest is deciding. */
    private static final int LEAD_BUFFER_MINUTES = 2;
    static final int HOLD_MINUTES = 10;
    static final int VERIFICATION_HOLD_MINUTES = 30;
    private static final int MAX_ACTIVE_PER_PHONE = 3;
    private static final int GRID_MINUTES = 5;
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    public record BookingRequest(String guestPhone, String guestName, Long roomId, Long themeId,
                                 Long packageId, String scheduledStart, BookingType bookingType) {
        public BookingRequest(String guestPhone, String guestName, Long roomId, Long themeId,
                              Long packageId, String scheduledStart) {
            this(guestPhone, guestName, roomId, themeId, packageId, scheduledStart, BookingType.FIXED_TIME);
        }
    }

    private final StudioRepository studios;
    private final OperatingDayService operatingDays;
    private final OperatingDayRepository operatingDayRepo;
    private final RoomRepository rooms;
    private final RoomThemeService themes;
    private final BookingPackageRepository packages;
    private final BookingRepository bookings;
    private final SessionRepository sessions;
    private final BookingCheckoutRepository checkouts;
    private final RoomSchedule schedule;
    private final BookingPlacement placement;
    private final QrLinkService qrLinks;
    private final RoomQueueBridge queueBridge;
    private final RoomReservationService roomReservations;
    private final QueueSweepService queueSweep;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;

    public GuestBookingService(StudioRepository studios, OperatingDayService operatingDays,
                               OperatingDayRepository operatingDayRepo, RoomRepository rooms, RoomThemeService themes,
                               BookingPackageRepository packages, BookingRepository bookings,
                               SessionRepository sessions, BookingCheckoutRepository checkouts, RoomSchedule schedule,
                               BookingPlacement placement, QrLinkService qrLinks,
                               RoomQueueBridge queueBridge, RoomReservationService roomReservations,
                               QueueSweepService queueSweep, PlatformTransactionManager txManager, Clock clock) {
        this.studios = studios;
        this.operatingDays = operatingDays;
        this.operatingDayRepo = operatingDayRepo;
        this.rooms = rooms;
        this.themes = themes;
        this.packages = packages;
        this.bookings = bookings;
        this.sessions = sessions;
        this.checkouts = checkouts;
        this.schedule = schedule;
        this.placement = placement;
        this.qrLinks = qrLinks;
        this.queueBridge = queueBridge;
        this.roomReservations = roomReservations;
        this.queueSweep = queueSweep;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /** Everything the Guest chooses from: Rooms with Themes and waiting counts, and Packages. */
    @Transactional
    public Map<String, Object> catalog(String code) {
        Studio studio = findStudio(code);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("studioName", studio.getName());
        List<BookingPackage> offered = activePackages(studio.getId());
        List<Room> activeRooms = rooms.findByStudioIdAndActiveOrderByDisplayOrderAscIdAsc(studio.getId(), true);
        boolean open = studio.isOnlineBookingEnabled() && !offered.isEmpty() && !activeRooms.isEmpty();
        out.put("bookingOpen", open);
        if (!open) return out;

        OperatingDay day = operatingDays.getOrCreateToday(studio.getId());
        Instant now = Instant.now(clock);
        day = queueSweep.sweepStudioDay(studio.getId(), day, now, false);
        List<Session> daySessions = sessions.findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                studio.getId(), day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookings.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studio.getId(), day.getId())) {
            bookingsById.put(b.getId(), b);
        }
        List<Session> waiting = daySessions.stream().filter(s -> s.getStatus() == SessionStatus.WAITING).toList();
        Map<Long, List<Map<String, Object>>> themesByRoom = themes.viewsByRoom(studio.getId());

        List<Map<String, Object>> roomViews = new ArrayList<>();
        for (Room room : activeRooms) {
            List<Session> inRoom = waiting.stream().filter(s -> s.getRoomId().equals(room.getId())).toList();
            List<Map<String, Object>> themeViews = new ArrayList<>();
            for (Map<String, Object> theme : themesByRoom.getOrDefault(room.getId(), List.of())) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("id", theme.get("id"));
                t.put("name", theme.get("name"));
                t.put("previewUrl", theme.get("previewUrl"));
                t.put("waitingCount", inRoom.stream().filter(s -> theme.get("id").equals(s.getThemeId())).count());
                themeViews.add(t);
            }
            RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, room, bookingsById, daySessions, now);
            List<Integer> starts = offeredFixedStartsForRoom(day, room, eval, SessionDurationPolicy.single(room), now);
            Map<Long, Integer> minutesByPackage = new LinkedHashMap<>();
            for (BookingPackage p : offered) {
                minutesByPackage.put(p.getId(), SessionDurationPolicy.minutesFor(room, p.getShootCount()));
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", room.getId());
            r.put("name", room.getName());
            r.put("description", room.getDescription());
            r.put("waitingCount", inRoom.size());
            r.put("nextStart", starts.isEmpty() ? null : format(starts.get(0)));
            r.put("waitRangeMin", eval.waitForNewLive().minMinutes());
            r.put("waitRangeMax", eval.waitForNewLive().maxMinutes());
            r.put("liveQueueOpen", eval.acceptsLiveBooking());
            r.put("minutesByPackage", minutesByPackage);
            r.put("themes", themeViews);
            roomViews.add(r);
        }
        out.put("dayDate", day.getDayDate().toString());
        out.put("openTime", HHMM.format(day.getOpenTime()));
        out.put("closeTime", HHMM.format(day.getCloseTime()));
        out.put("leadMinutes", LEAD_MINUTES);
        out.put("paymentEnabled", studio.isPaymentEnabled());
        out.put("rooms", roomViews);
        out.put("packages", offered.stream().map(OnlineBookingSettingsService::toView).toList());
        return out;
    }

    @Transactional
    public Map<String, Object> slots(String code, long roomId, long packageId) {
        Studio studio = requireOpen(findStudio(code));
        Room room = findRoom(studio.getId(), roomId);
        int minutes = SessionDurationPolicy.minutesFor(room, findPackage(studio.getId(), packageId).getShootCount());
        OperatingDay day = operatingDays.getOrCreateToday(studio.getId());
        Instant now = Instant.now(clock);
        day = queueSweep.sweepStudioDay(studio.getId(), day, now, false);

        List<Session> daySessions = sessions.findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                studio.getId(), day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookings.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studio.getId(), day.getId())) {
            bookingsById.put(b.getId(), b);
        }
        RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, room, bookingsById, daySessions, now);
        boolean liveOpen = RoomScheduler.acceptsLiveBooking(
                eval.safeTimeline().liveQueueEndMinute(),
                BookingPlacement.toMinutes(day.getCloseTime()),
                minutes,
                room.getChangeoverMinutes());

        List<Map<String, Object>> views = new ArrayList<>();
        for (int start : offeredFixedStartsForRoom(day, room, eval, minutes, now)) {
            views.add(Map.of("start", format(start), "end", format(start + minutes)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("durationMinutes", minutes);
        out.put("slots", views);
        out.put("liveQueueOpen", liveOpen);
        out.put("waitRangeMin", eval.waitForNewLive().minMinutes());
        out.put("waitRangeMax", eval.waitForNewLive().maxMinutes());
        return out;
    }

    /** Books immediately, or holds the slot and returns a Checkout when online payment applies. */
    @Transactional
    public Map<String, Object> book(String code, BookingRequest in) {
        Studio studio = requireOpen(findStudio(code));
        String phone = normalizePhone(in.guestPhone());
        if (in.roomId() == null || in.packageId() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY", "Dữ liệu không hợp lệ");
        }
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studio.getId());
        Instant now = Instant.now(clock);
        day = queueSweep.sweepStudioDay(studio.getId(), day, now, true);

        Room room = findRoom(studio.getId(), in.roomId());
        BookingPackage pack = findPackage(studio.getId(), in.packageId());
        if (in.themeId() == null && !themes.viewsForRoom(studio.getId(), in.roomId()).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "THEME_REQUIRED", "Vui lòng chọn chủ đề chụp");
        }
        BookingType type = in.bookingType() == null ? BookingType.FIXED_TIME : in.bookingType();
        int minutes = SessionDurationPolicy.minutesFor(room, pack.getShootCount());
        requirePhoneQuota(day, phone, now);

        List<Session> daySessions = sessions.findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(
                studio.getId(), day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookings.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studio.getId(), day.getId())) {
            bookingsById.put(b.getId(), b);
        }
        RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, room, bookingsById, daySessions, now);

        if (type == BookingType.LIVE) {
            if (!RoomScheduler.acceptsLiveBooking(
                    eval.safeTimeline().liveQueueEndMinute(),
                    BookingPlacement.toMinutes(day.getCloseTime()),
                    minutes,
                    room.getChangeoverMinutes())) {
                throw new ApiException(HttpStatus.CONFLICT, "LIVE_QUEUE_CLOSED",
                        Map.of("roomName", room.getName()),
                        "Hàng chờ trực tiếp cho Phòng này đã đóng trước giờ đóng cửa");
            }
            List<Segment> plan = placement.plan(
                    day,
                    List.of(new SegmentInput(in.roomId(), null, minutes, pack.getShootCount(), in.themeId())),
                    BookingType.LIVE,
                    null,
                    now);
            if (studio.isPaymentEnabled() && pack.getPriceVnd() > 0) {
                BookingCheckout held = hold(day, plan.get(0), pack, phone, in.guestName(), BookingType.LIVE, now);
                return Map.of("status", "AWAITING_PAYMENT", "checkoutToken", held.getToken());
            }
            Booking booking = onlineBooking(phone, QueueBoardService.sanitizeGuestName(in.guestName()),
                    pack.getName(), pack.getPriceVnd(), BookingType.LIVE);
            placement.commit(day, booking, plan, null, now);
            queueBridge.recalculateLiveEstimatedStarts(studio.getId(), day, Set.of(room.getId()), now);
            return booked(booking);
        }

        LocalTime start = BookingPlacement.parseStart(in.scheduledStart());
        if (startInstant(day, start).isBefore(now.plus(Duration.ofMinutes(LEAD_MINUTES)))) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_TOO_SOON", Map.of("minutes", LEAD_MINUTES),
                    "Vui lòng chọn giờ cách hiện tại ít nhất " + LEAD_MINUTES + " phút");
        }

        List<Integer> offered = offeredFixedStartsForRoom(day, room, eval, minutes, now);
        String requestedStr = HHMM.format(start);
        List<String> alternatives = offered.stream()
                .map(GuestBookingService::format)
                .filter(s -> !s.equals(requestedStr))
                .limit(6)
                .toList();
        int requestedMin = BookingPlacement.toMinutes(start);
        if (!offered.contains(requestedMin)) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("roomName", room.getName());
            params.put("scheduledStart", requestedStr);
            if (!alternatives.isEmpty()) params.put("alternatives", alternatives);
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_CONFLICT", params,
                    "Khung giờ này không còn trống. Vui lòng chọn một khung giờ khác");
        }

        List<Segment> plan;
        try {
            plan = placement.plan(day, List.of(new SegmentInput(
                    in.roomId(), in.scheduledStart(), minutes, pack.getShootCount(), in.themeId())),
                    BookingType.FIXED_TIME, null, now);
        } catch (ApiException ex) {
            if (ex.getStatus() == HttpStatus.CONFLICT && !alternatives.isEmpty()) {
                Map<String, Object> enriched = new LinkedHashMap<>(ex.getParams());
                enriched.put("alternatives", alternatives);
                throw new ApiException(ex.getStatus(), ex.getCode(), enriched, ex.getMessage());
            }
            throw ex;
        }

        if (studio.isPaymentEnabled() && pack.getPriceVnd() > 0) {
            BookingCheckout held = hold(day, plan.get(0), pack, phone, in.guestName(), BookingType.FIXED_TIME, now);
            roomReservations.reserveForCheckout(
                    day, room, held.getToken(), plan.get(0).start(), plan.get(0).durationMinutes(), now, alternatives);
            return Map.of("status", "AWAITING_PAYMENT", "checkoutToken", held.getToken());
        }
        Booking booking = onlineBooking(phone, QueueBoardService.sanitizeGuestName(in.guestName()),
                pack.getName(), pack.getPriceVnd(), BookingType.FIXED_TIME);
        placement.commit(day, booking, plan, null, now);
        return booked(booking);
    }

    @Transactional
    public Map<String, Object> checkout(String token) {
        BookingCheckout c = checkouts.findById(token).orElseThrow(GuestBookingService::checkoutNotFound);
        Instant now = Instant.now(clock);
        if ((c.getStatus() == BookingCheckout.Status.OPEN
                || c.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION)
                && !now.isBefore(c.getExpiresAt())) {
            OperatingDay day = operatingDays.getOrCreateAndLockToday(c.getStudioId());
            BookingCheckout fresh = checkouts.findById(token).orElseThrow(GuestBookingService::checkoutNotFound);
            if ((fresh.getStatus() == BookingCheckout.Status.OPEN
                    || fresh.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION)
                    && !now.isBefore(fresh.getExpiresAt())) {
                fresh.setStatus(BookingCheckout.Status.CANCELED);
                checkouts.saveAndFlush(fresh);
                roomReservations.releaseForCheckout(fresh.getToken(), now);
                day.bumpRevision();
                operatingDayRepo.saveAndFlush(day);
            }
            c = fresh;
        }
        return toView(c, now);
    }

    /**
     * Guest reports the bank transfer was sent (ADR-0005):
     * - Strict 10-minute expiry on OPEN Checkouts: expired OPEN Checkouts are rejected with 409 CHECKOUT_EXPIRED.
     * - Moves OPEN -> AWAITING_VERIFICATION (30-min hold), keeps room_reservation intact, and does NOT create
     *   a Booking or Queue Board entry until Staff confirm payment.
     * - Safe to repeat while AWAITING_VERIFICATION or after COMPLETED.
     */
    @Transactional
    public Map<String, Object> confirm(String token) {
        long studioId = checkouts.findStudioId(token).orElseThrow(GuestBookingService::checkoutNotFound);
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        BookingCheckout c = checkouts.findById(token).orElseThrow(GuestBookingService::checkoutNotFound);
        if (c.getStatus() == BookingCheckout.Status.COMPLETED && c.getBookingId() != null) {
            return booked(bookings.findByIdAndStudioId(c.getBookingId(), studioId)
                    .orElseThrow(GuestBookingService::checkoutNotFound));
        }
        if (c.getStatus() == BookingCheckout.Status.CANCELED || !c.getOperatingDayId().equals(day.getId())) {
            throw checkoutExpired(c);
        }
        if (!now.isBefore(c.getExpiresAt())) {
            expireCheckoutInNewTx(studioId, c.getToken(), now);
            throw checkoutExpired(c);
        }
        if (c.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION) {
            return Map.of(
                    "status", "AWAITING_VERIFICATION",
                    "checkoutToken", c.getToken(),
                    "expiresAt", c.getExpiresAt().toString());
        }

        // Strict transition OPEN -> AWAITING_VERIFICATION (30-min verification hold, off Queue Board)
        c.setStatus(BookingCheckout.Status.AWAITING_VERIFICATION);
        c.setTransferSubmittedAt(now);
        c.setExpiresAt(now.plus(Duration.ofMinutes(VERIFICATION_HOLD_MINUTES)));
        checkouts.saveAndFlush(c);
        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return Map.of(
                "status", "AWAITING_VERIFICATION",
                "checkoutToken", c.getToken(),
                "expiresAt", c.getExpiresAt().toString());
    }

    /** Lists Checkouts currently awaiting Staff payment verification on today's Operating Day. */
    @Transactional
    public List<Map<String, Object>> listPendingCheckouts(long studioId) {
        OperatingDay day = operatingDays.getOrCreateToday(studioId);
        Instant now = Instant.now(clock);
        day = queueSweep.sweepStudioDay(studioId, day, now, false);
        Map<Long, String> roomNames = new HashMap<>();
        for (Room r : rooms.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId)) {
            roomNames.put(r.getId(), r.getName());
        }
        return checkouts.findPendingVerification(studioId, day.getId(), now).stream()
                .map(c -> toPendingCheckoutView(c, roomNames.getOrDefault(c.getRoomId(), "")))
                .toList();
    }

    /**
     * Staff confirms bank transfer receipt: atomically promotes room_reservation (checkout_token -> session_id),
     * creates a PAID BOOKING_LINK Booking + persistent QR Link, marks Checkout COMPLETED, and bumps board revision.
     */
    @Transactional
    public Map<String, Object> confirmCheckoutPayment(long studioId, String token, long staffAccountId) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        day = queueSweep.sweepStudioDay(studioId, day, now, true);

        BookingCheckout c = checkouts.findById(token)
                .filter(ch -> ch.getStudioId().equals(studioId))
                .orElseThrow(GuestBookingService::checkoutNotFound);

        if (c.getStatus() == BookingCheckout.Status.COMPLETED && c.getBookingId() != null) {
            Booking existing = bookings.findByIdAndStudioId(c.getBookingId(), studioId)
                    .orElseThrow(GuestBookingService::checkoutNotFound);
            return Map.of("ok", true, "changed", false, "bookingId", existing.getId(),
                    "ticketNumber", existing.getTicketNumber());
        }
        if (c.getStatus() != BookingCheckout.Status.AWAITING_VERIFICATION
                || !c.getOperatingDayId().equals(day.getId())
                || !now.isBefore(c.getExpiresAt())) {
            if (c.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION && !now.isBefore(c.getExpiresAt())) {
                expireCheckoutInNewTx(studioId, c.getToken(), now);
            }
            throw checkoutExpired(c);
        }

        List<Segment> plan = placement.plan(
                day,
                List.of(new SegmentInput(
                        c.getRoomId(),
                        c.getBookingType() == BookingType.FIXED_TIME ? HHMM.format(c.getScheduledStart()) : null,
                        c.getDurationMinutes(),
                        c.getShootCount(),
                        c.getThemeId())),
                c.getBookingType(),
                c.getToken(),
                now);

        Booking booking = onlineBooking(
                c.getGuestPhone(), c.getGuestName(), c.getPackageName(), c.getPriceVnd(), c.getBookingType());
        booking.setPaymentStatus(PaymentStatus.PAID);
        booking.setPaymentRef(c.getPaymentRef());
        booking.setSeenAt(now);
        placement.commit(day, booking, plan, c.getToken(), now);
        if (booking.getType() == BookingType.LIVE) {
            queueBridge.recalculateLiveEstimatedStarts(studioId, day, Set.of(c.getRoomId()), now);
        }
        String guestToken = qrLinks.getOrCreateForBooking(studioId, booking.getId()).token();

        c.setStatus(BookingCheckout.Status.COMPLETED);
        c.setBookingId(booking.getId());
        c.setVerifiedById(staffAccountId);
        c.setVerifiedAt(now);
        checkouts.saveAndFlush(c);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("changed", true);
        out.put("bookingId", booking.getId());
        out.put("ticketNumber", booking.getTicketNumber());
        out.put("guestToken", guestToken);
        return out;
    }

    /** Staff rejects a pending bank transfer: marks Checkout CANCELED and releases any room_reservation. */
    @Transactional
    public Map<String, Object> rejectCheckoutPayment(long studioId, String token, long staffAccountId, String reasonRaw) {
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);

        BookingCheckout c = checkouts.findById(token)
                .filter(ch -> ch.getStudioId().equals(studioId))
                .orElseThrow(GuestBookingService::checkoutNotFound);

        if (c.getStatus() == BookingCheckout.Status.CANCELED) {
            return Map.of("ok", true, "changed", false);
        }
        if (c.getStatus() == BookingCheckout.Status.COMPLETED) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_CHECKOUT_STATUS",
                    "Giao dịch này đã được xác nhận và không thể từ chối");
        }

        String reason = reasonRaw == null ? null : reasonRaw.trim();
        if (reason != null && reason.length() > 300) reason = reason.substring(0, 300);

        c.setStatus(BookingCheckout.Status.CANCELED);
        c.setVerifiedById(staffAccountId);
        c.setVerifiedAt(now);
        c.setRejectedReason(reason != null && !reason.isBlank() ? reason : null);
        checkouts.saveAndFlush(c);
        roomReservations.releaseForCheckout(c.getToken(), now);

        day.bumpRevision();
        operatingDayRepo.saveAndFlush(day);

        return Map.of("ok", true, "changed", true);
    }

    public static Map<String, Object> toPendingCheckoutView(BookingCheckout c, String roomName) {
        int start = BookingPlacement.toMinutes(c.getScheduledStart());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", c.getToken());
        out.put("roomId", c.getRoomId());
        out.put("roomName", roomName);
        out.put("guestName", c.getGuestName());
        out.put("guestPhone", c.getGuestPhone());
        out.put("packageName", c.getPackageName());
        out.put("shootCount", c.getShootCount());
        out.put("priceVnd", c.getPriceVnd());
        out.put("bookingType", c.getBookingType().name());
        out.put("scheduledStart", format(start));
        out.put("scheduledEnd", format(start + c.getDurationMinutes()));
        out.put("durationMinutes", c.getDurationMinutes());
        out.put("paymentRef", c.getPaymentRef());
        out.put("transferSubmittedAt", c.getTransferSubmittedAt() != null ? c.getTransferSubmittedAt().toString() : null);
        out.put("expiresAt", c.getExpiresAt().toString());
        out.put("createdAt", c.getCreatedAt().toString());
        return out;
    }

    /** The Guest went back before paying, so the slot is released at once. Does nothing after completion. */
    @Transactional
    public Map<String, Object> cancel(String token) {
        long studioId = checkouts.findStudioId(token).orElseThrow(GuestBookingService::checkoutNotFound);
        OperatingDay day = operatingDays.getOrCreateAndLockToday(studioId);
        Instant now = Instant.now(clock);
        BookingCheckout c = checkouts.findById(token).orElseThrow(GuestBookingService::checkoutNotFound);
        if (c.getStatus() == BookingCheckout.Status.OPEN) {
            c.setStatus(BookingCheckout.Status.CANCELED);
            checkouts.save(c);
            roomReservations.releaseForCheckout(c.getToken(), now);
            day.bumpRevision();
            operatingDayRepo.save(day);
        }
        return toView(c, now);
    }

    /** Keeps Vietnamese numbers as 0xxxxxxxxx and visitors' numbers in +country form. */
    static String normalizePhone(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\s().-]", "");
        if (s.startsWith("+84")) s = "0" + s.substring(3);
        else if (s.matches("84\\d{9}")) s = "0" + s.substring(2);
        if (!s.matches("0\\d{9}") && !s.matches("\\+[1-9]\\d{7,14}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE", "Vui lòng nhập số điện thoại hợp lệ");
        }
        return s;
    }

    private List<Integer> offeredFixedStartsForRoom(
            OperatingDay day, Room room, RoomEvaluation eval, int minutes, Instant now) {
        ZonedDateTime earliest = now.atZone(ClockConfig.STUDIO_ZONE)
                .plusMinutes(LEAD_MINUTES + LEAD_BUFFER_MINUTES);
        if (!earliest.toLocalDate().equals(day.getDayDate())) return List.of();
        int fromNow = (earliest.getHour() * 60 + earliest.getMinute()) / GRID_MINUTES * GRID_MINUTES + GRID_MINUTES;
        int from = Math.max(BookingPlacement.toMinutes(day.getOpenTime()), fromNow);
        List<FixedReservation> activeReservations = roomReservations.findActiveReservations(day, room.getId());
        return RoomScheduler.offeredFixedStarts(
                from,
                BookingPlacement.toMinutes(day.getCloseTime()),
                eval.safeTimeline().liveQueueEndMinute(),
                minutes,
                room.getChangeoverMinutes(),
                room.getMaxFixedPerHour(),
                activeReservations);
    }

    private BookingCheckout hold(OperatingDay day, Segment seg, BookingPackage pack, String phone, String guestName,
                                 BookingType bookingType, Instant now) {
        BookingCheckout c = new BookingCheckout();
        c.setToken(PublicTokens.urlToken());
        c.setStudioId(day.getStudioId());
        c.setOperatingDayId(day.getId());
        c.setRoomId(seg.room().getId());
        c.setThemeId(seg.theme() == null ? null : seg.theme().getId());
        c.setGuestName(QueueBoardService.sanitizeGuestName(guestName));
        c.setGuestPhone(phone);
        c.setPackageName(pack.getName());
        c.setShootCount(seg.shootCount());
        c.setPriceVnd(pack.getPriceVnd());
        c.setScheduledStart(seg.start());
        c.setDurationMinutes(seg.durationMinutes());
        c.setBookingType(bookingType);
        c.setPaymentRef("FF" + PublicTokens.readable(6));
        c.setExpiresAt(now.plus(Duration.ofMinutes(HOLD_MINUTES)));
        c.setCreatedAt(now);
        day.bumpRevision();
        operatingDayRepo.save(day);
        return checkouts.saveAndFlush(c);
    }

    /** Stops one phone number from filling the day; finished or canceled visits no longer count. */
    private void requirePhoneQuota(OperatingDay day, String phone, Instant now) {
        Set<Long> activeBookings = new HashSet<>();
        for (Session s : sessions.findByStudioIdAndOperatingDayIdAndStatusIn(
                day.getStudioId(), day.getId(), SessionStatus.ACTIVE_STATUSES)) {
            activeBookings.add(s.getBookingId());
        }
        long booked = bookings.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(
                        day.getStudioId(), day.getId()).stream()
                .filter(b -> phone.equals(b.getGuestPhone()) && activeBookings.contains(b.getId())).count();
        long held = checkouts.findActiveForQuota(day.getStudioId(), day.getId(), now).stream()
                .filter(c -> phone.equals(c.getGuestPhone())).count();
        if (booked + held >= MAX_ACTIVE_PER_PHONE) {
            throw new ApiException(HttpStatus.CONFLICT, "PHONE_BOOKING_LIMIT", Map.of("max", MAX_ACTIVE_PER_PHONE),
                    "Số điện thoại này đã có đủ lượt đặt trong hôm nay");
        }
    }

    private static Booking onlineBooking(
            String phone, String guestName, String packageName, long priceVnd, BookingType bookingType) {
        Booking b = new Booking();
        b.setSource(BookingSource.BOOKING_LINK);
        b.setType(bookingType);
        b.setGuestPhone(phone);
        b.setGuestName(guestName);
        b.setPackageName(packageName);
        b.setPriceVnd(priceVnd);
        return b;
    }

    private Map<String, Object> booked(Booking booking) {
        return Map.of("status", "BOOKED",
                "guestToken", qrLinks.getOrCreateForBooking(booking.getStudioId(), booking.getId()).token());
    }

    private Map<String, Object> toView(BookingCheckout c, Instant now) {
        Studio studio = studios.findById(c.getStudioId()).orElseThrow(GuestBookingService::checkoutNotFound);
        boolean openPayable = c.getStatus() == BookingCheckout.Status.OPEN && now.isBefore(c.getExpiresAt());
        boolean awaitingValid = c.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION && now.isBefore(c.getExpiresAt());
        boolean expiredByTimer = (c.getStatus() == BookingCheckout.Status.OPEN && !openPayable)
                || (c.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION && !awaitingValid)
                || (c.getStatus() == BookingCheckout.Status.CANCELED
                        && c.getVerifiedById() == null
                        && !now.isBefore(c.getExpiresAt()));
        String status = expiredByTimer ? "EXPIRED" : c.getStatus().name();
        int start = BookingPlacement.toMinutes(c.getScheduledStart());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status);
        out.put("bookingType", c.getBookingType().name());
        out.put("studioName", studio.getName());
        out.put("bookingCode", studio.getBookingCode());
        out.put("roomName", rooms.findByIdAndStudioId(c.getRoomId(), c.getStudioId()).map(Room::getName).orElse(""));
        out.put("packageName", c.getPackageName());
        out.put("scheduledStart", format(start));
        out.put("scheduledEnd", format(start + c.getDurationMinutes()));
        out.put("priceVnd", c.getPriceVnd());
        out.put("paymentRef", c.getPaymentRef());
        out.put("transferSubmittedAt", c.getTransferSubmittedAt() != null ? c.getTransferSubmittedAt().toString() : null);
        out.put("rejectedReason", c.getRejectedReason());
        out.put("expiresAt", c.getExpiresAt().toString());
        out.put("serverNow", now.toString());
        if (c.getStatus() == BookingCheckout.Status.COMPLETED && c.getBookingId() != null) {
            out.put("guestToken", qrLinks.getOrCreateForBooking(c.getStudioId(), c.getBookingId()).token());
        }
        // Without a held OPEN slot the bank details are withheld, so nobody pays for an expired checkout.
        if (openPayable && studio.getBankBin() != null && studio.getBankAccountNumber() != null) {
            Map<String, Object> bank = new LinkedHashMap<>();
            bank.put("bankBin", studio.getBankBin());
            bank.put("accountNumber", studio.getBankAccountNumber());
            bank.put("accountName", studio.getBankAccountName());
            bank.put("qrPayload", VietQrPayload.build(studio.getBankBin(), studio.getBankAccountNumber(),
                    c.getPriceVnd(), c.getPaymentRef()));
            out.put("transfer", bank);
        }
        return out;
    }

    private Studio findStudio(String code) {
        return studios.findByBookingCode(code)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_LINK_NOT_FOUND",
                        "Liên kết đặt chỗ không tồn tại"));
    }

    private static Studio requireOpen(Studio studio) {
        if (!studio.isOnlineBookingEnabled()) {
            throw new ApiException(HttpStatus.CONFLICT, "ONLINE_BOOKING_CLOSED",
                    "Studio hiện không nhận đặt chỗ trực tuyến");
        }
        return studio;
    }

    private Room findRoom(long studioId, long roomId) {
        return rooms.findByIdAndStudioId(roomId, studioId).filter(Room::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND",
                        "Không tìm thấy Phòng trong Studio này"));
    }

    private BookingPackage findPackage(long studioId, long packageId) {
        return packages.findByIdAndStudioId(packageId, studioId).filter(BookingPackage::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PACKAGE_NOT_FOUND",
                        "Không tìm thấy gói chụp này"));
    }

    private List<BookingPackage> activePackages(long studioId) {
        return packages.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId).stream()
                .filter(BookingPackage::isActive).toList();
    }

    private static Instant startInstant(OperatingDay day, LocalTime start) {
        return ZonedDateTime.of(day.getDayDate(), start, ClockConfig.STUDIO_ZONE).toInstant();
    }

    private static String format(int minutes) {
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }

    private static ApiException checkoutNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "CHECKOUT_NOT_FOUND", "Không tìm thấy đơn đặt chỗ này");
    }

    /** Commits expired-checkout cleanup in an independent transaction so throwing 409 never rolls it back. */
    private void expireCheckoutInNewTx(long studioId, String token, Instant now) {
        requiresNewTx.executeWithoutResult(tx -> {
            checkouts.findById(token).ifPresent(fresh -> {
                if ((fresh.getStatus() == BookingCheckout.Status.OPEN
                        || fresh.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION)
                        && !now.isBefore(fresh.getExpiresAt())) {
                    fresh.setStatus(BookingCheckout.Status.CANCELED);
                    checkouts.saveAndFlush(fresh);
                    roomReservations.releaseForCheckout(fresh.getToken(), now);
                    operatingDays.bumpTodayRevisionIfPresent(studioId);
                }
            });
        });
    }

    private static ApiException checkoutExpired(BookingCheckout c) {
        return new ApiException(HttpStatus.CONFLICT, "CHECKOUT_EXPIRED",
                Map.of("paymentRef", c.getPaymentRef()),
                "Thời gian giữ chỗ thanh toán đã hết hạn. Vui lòng chọn lại lượt mới hoặc báo mã "
                        + c.getPaymentRef() + " tại quầy nếu đã chuyển khoản");
    }
}
