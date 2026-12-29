package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.BookingCheckout;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.SessionStatus;
import com.favorifoto.queue.repo.BookingCheckoutRepository;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.QrLinkRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.repo.StudioRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lightweight 1-minute scheduled + lazy sweep:
 * 1) Automatically closes unarrived WAITING Bookings as CANCELED (releasing room_reservation rows)
 *    once {@code now >= max(earliest_scheduled_start, created_at) + 60 min}.
 * 2) Releases expired OPEN Checkouts (past 10-min hold) so their room_reservation rows free up promptly.
 */
@Service
public class QueueSweepService {
    private static final Logger log = LoggerFactory.getLogger(QueueSweepService.class);
    public static final Duration AUTO_CANCEL_AFTER = Duration.ofHours(1);

    private final StudioRepository studioRepo;
    private final OperatingDayService operatingDays;
    private final OperatingDayRepository operatingDayRepo;
    private final BookingRepository bookingRepo;
    private final SessionRepository sessionRepo;
    private final BookingCheckoutRepository checkoutRepo;
    private final QrLinkRepository qrLinkRepo;
    private final RoomReservationService roomReservations;
    private final TransactionTemplate txTemplate;
    private final Clock clock;

    public QueueSweepService(
            StudioRepository studioRepo,
            OperatingDayService operatingDays,
            OperatingDayRepository operatingDayRepo,
            BookingRepository bookingRepo,
            SessionRepository sessionRepo,
            BookingCheckoutRepository checkoutRepo,
            QrLinkRepository qrLinkRepo,
            RoomReservationService roomReservations,
            PlatformTransactionManager txManager,
            Clock clock) {
        this.studioRepo = studioRepo;
        this.operatingDays = operatingDays;
        this.operatingDayRepo = operatingDayRepo;
        this.bookingRepo = bookingRepo;
        this.sessionRepo = sessionRepo;
        this.checkoutRepo = checkoutRepo;
        this.qrLinkRepo = qrLinkRepo;
        this.roomReservations = roomReservations;
        this.txTemplate = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /** Pure rule helper for 1-hour auto-cancel: true iff {@code now >= max(earliestScheduledStart, createdAt) + 1h}. */
    public static boolean isAutoCancelDue(Instant earliestScheduledStart, Instant createdAt, Instant now) {
        if (now == null) return false;
        Instant anchor;
        if (earliestScheduledStart != null && createdAt != null) {
            anchor = earliestScheduledStart.isAfter(createdAt) ? earliestScheduledStart : createdAt;
        } else if (earliestScheduledStart != null) {
            anchor = earliestScheduledStart;
        } else if (createdAt != null) {
            anchor = createdAt;
        } else {
            return false;
        }
        return !now.isBefore(anchor.plus(AUTO_CANCEL_AFTER));
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 60_000L)
    public void scheduledSweepAllStudios() {
        Instant now = Instant.now(clock);
        var today = now.atZone(ClockConfig.STUDIO_ZONE).toLocalDate();
        for (var studio : studioRepo.findAll()) {
            try {
                txTemplate.executeWithoutResult(status ->
                        operatingDayRepo.findByStudioIdAndDayDate(studio.getId(), today)
                                .ifPresent(day -> sweepStudioDay(studio.getId(), day, now, false)));
            } catch (Exception ex) {
                log.warn("Scheduled sweep failed for studio {}: {}", studio.getId(), ex.getMessage());
            }
        }
    }

    @Transactional
    public OperatingDay sweepStudioDay(long studioId, OperatingDay day, Instant now, boolean alreadyLocked) {
        List<Booking> dayBookings = bookingRepo
                .findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studioId, day.getId());
        List<Session> daySessions = sessionRepo
                .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studioId, day.getId());

        Map<Long, List<Session>> sessionsByBooking = new HashMap<>();
        for (Session s : daySessions) {
            sessionsByBooking.computeIfAbsent(s.getBookingId(), k -> new ArrayList<>()).add(s);
        }

        List<Booking> toCancel = new ArrayList<>();
        for (Booking b : dayBookings) {
            if (b.getArrivedAt() != null) continue;
            List<Session> bSessions = sessionsByBooking.getOrDefault(b.getId(), List.of());
            if (bSessions.isEmpty()) continue;
            boolean hasWaiting = false;
            boolean hasProgressed = false;
            Instant earliestStart = null;
            for (Session s : bSessions) {
                if (s.getStatus() == SessionStatus.WAITING) {
                    hasWaiting = true;
                    Instant startInst = ZonedDateTime.of(
                            day.getDayDate(), s.getScheduledStart(), ClockConfig.STUDIO_ZONE).toInstant();
                    if (earliestStart == null || startInst.isBefore(earliestStart)) {
                        earliestStart = startInst;
                    }
                } else if (s.getStatus() == SessionStatus.ON_AIR
                        || s.getStatus() == SessionStatus.REMIND
                        || s.getStatus() == SessionStatus.DONE) {
                    hasProgressed = true;
                }
            }
            if (hasWaiting && !hasProgressed && isAutoCancelDue(earliestStart, b.getCreatedAt(), now)) {
                toCancel.add(b);
            }
        }

        List<BookingCheckout> expiredCheckouts = checkoutRepo
                .findByStudioIdAndOperatingDayIdAndStatusInAndExpiresAtLessThanEqual(
                        studioId,
                        day.getId(),
                        List.of(BookingCheckout.Status.OPEN, BookingCheckout.Status.AWAITING_VERIFICATION),
                        now);

        if (toCancel.isEmpty() && expiredCheckouts.isEmpty()) {
            return day;
        }

        OperatingDay lockedDay = alreadyLocked ? day : operatingDays.lockFresh(day);
        boolean mutated = false;

        // Re-check every candidate Booking AFTER acquiring the PESSIMISTIC_WRITE day lock
        // so concurrent counter Arrivals or Starts are never overwritten.
        for (Booking candidate : toCancel) {
            Booking freshBooking = bookingRepo.findByIdAndStudioId(candidate.getId(), studioId).orElse(null);
            if (freshBooking == null || freshBooking.getArrivedAt() != null) continue;
            List<Session> freshSessions = sessionRepo.findByBookingIdOrderBySequenceOrderAscIdAsc(freshBooking.getId());
            boolean hasProgressed = freshSessions.stream().anyMatch(s ->
                    s.getStatus() == SessionStatus.ON_AIR
                            || s.getStatus() == SessionStatus.REMIND
                            || s.getStatus() == SessionStatus.DONE);
            if (hasProgressed) continue;
            Instant earliestStart = null;
            for (Session s : freshSessions) {
                if (s.getStatus() == SessionStatus.WAITING) {
                    Instant startInst = ZonedDateTime.of(
                            lockedDay.getDayDate(), s.getScheduledStart(), ClockConfig.STUDIO_ZONE).toInstant();
                    if (earliestStart == null || startInst.isBefore(earliestStart)) {
                        earliestStart = startInst;
                    }
                }
            }
            if (!isAutoCancelDue(earliestStart, freshBooking.getCreatedAt(), now)) continue;

            List<Long> canceledIds = new ArrayList<>();
            for (Session s : freshSessions) {
                if (s.getStatus() == SessionStatus.WAITING) {
                    s.setStatus(SessionStatus.CANCELED);
                    s.setCalledAt(null);
                    s.setFinishedAt(now);
                    sessionRepo.save(s);
                    canceledIds.add(s.getId());
                    mutated = true;
                }
            }
            if (!canceledIds.isEmpty()) {
                roomReservations.releaseForSessions(canceledIds, now);
                qrLinkRepo.findByBookingIdAndStudioId(freshBooking.getId(), studioId).ifPresent(qr -> {
                    Instant recalculated = QrLinkExpirationCalculator.computeExpiresAt(lockedDay, freshSessions, now);
                    if (!recalculated.equals(qr.getExpiresAt())) {
                        qr.setExpiresAt(recalculated);
                        qrLinkRepo.save(qr);
                    }
                });
            }
        }

        // Re-load each Checkout AFTER acquiring the day lock so concurrent transfer submissions (+30m)
        // or Staff confirmations (COMPLETED) are never overwritten by stale pre-lock rows.
        for (BookingCheckout candidate : expiredCheckouts) {
            BookingCheckout fresh = checkoutRepo.findById(candidate.getToken()).orElse(null);
            if (fresh == null) continue;
            if ((fresh.getStatus() == BookingCheckout.Status.OPEN
                    || fresh.getStatus() == BookingCheckout.Status.AWAITING_VERIFICATION)
                    && !now.isBefore(fresh.getExpiresAt())) {
                fresh.setStatus(BookingCheckout.Status.CANCELED);
                checkoutRepo.save(fresh);
                roomReservations.releaseForCheckout(fresh.getToken(), now);
                mutated = true;
            }
        }

        if (mutated) {
            sessionRepo.flush();
            checkoutRepo.flush();
            lockedDay.bumpRevision();
            operatingDayRepo.saveAndFlush(lockedDay);
        }
        return lockedDay;
    }
}
