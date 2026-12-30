package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.StudioRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves GMT+7 Operating Days with automatic lazy 00:00 rollover resetting tickets to #1.
 */
@Service
public class OperatingDayService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final OperatingDayRepository days;
    private final StudioRepository studios;
    private final EntityManager entityManager;
    private final Clock clock;

    public OperatingDayService(OperatingDayRepository days, StudioRepository studios,
                               EntityManager entityManager, Clock clock) {
        this.days = days;
        this.studios = studios;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    public LocalDate todayDate() {
        return clock.instant().atZone(ClockConfig.STUDIO_ZONE).toLocalDate();
    }

    public Instant nowInstant() {
        return clock.instant();
    }

    /**
     * Resolves today's Operating Day in GMT+7 for the given Studio, lazily creating it on first access
     * after 00:00 GMT+7 with ticket #1 and revision 0.
     * Serializes first-insert races via a PESSIMISTIC_WRITE lock on the parent Studio row so concurrent
     * initial page-load calls (/api/operating-day/today, /api/board, /api/task) never collide.
     */
    @Transactional
    public OperatingDay getOrCreateToday(long studioId) {
        LocalDate today = todayDate();
        return days.findByStudioIdAndDayDate(studioId, today).orElseGet(() -> {
            Studio studio = studios.lockById(studioId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));
            return days.findByStudioIdAndDayDate(studioId, today).orElseGet(() -> {
                OperatingDay created = new OperatingDay();
                created.setStudioId(studioId);
                created.setDayDate(today);
                created.setOpenTime(studio.getDefaultOpenTime());
                created.setCloseTime(studio.getDefaultCloseTime());
                created.setNextTicketNumber(1);
                created.setRevision(0);
                return days.saveAndFlush(created);
            });
        });
    }

    /**
     * Ensures today's GMT+7 Operating Day exists and acquires a PESSIMISTIC_WRITE row lock
     * within the caller's active transaction for atomic ticket assignment & conflict validation.
     */
    @Transactional
    public OperatingDay getOrCreateAndLockToday(long studioId) {
        return lockFresh(getOrCreateToday(studioId));
    }

    /**
     * Locks the row and reloads it. A lock query alone keeps the copy already in memory, so a request that waited
     * for the lock would reuse the previous request's ticket number and write stale values back.
     */
    OperatingDay lockFresh(OperatingDay day) {
        entityManager.refresh(day, LockModeType.PESSIMISTIC_WRITE);
        return day;
    }

    /** Acquires a PESSIMISTIC_WRITE lock on today's Operating Day if it already exists. */
    @Transactional
    public void lockTodayIfPresent(long studioId) {
        days.lockByStudioIdAndDayDate(studioId, todayDate());
    }

    /** Bumps today's Operating Day revision if lazily created, so board polls pick up Room changes immediately. */
    @Transactional
    public void bumpTodayRevisionIfPresent(long studioId) {
        LocalDate today = todayDate();
        days.lockByStudioIdAndDayDate(studioId, today).ifPresent(day -> {
            day.bumpRevision();
            days.save(day);
        });
    }

    /** Updates today's Operating Day hours if today has already been lazily created. */
    @Transactional
    public void syncTodayHoursIfPresent(long studioId, LocalTime openTime, LocalTime closeTime) {
        LocalDate today = todayDate();
        days.lockByStudioIdAndDayDate(studioId, today).ifPresent(day -> {
            if (!openTime.equals(day.getOpenTime()) || !closeTime.equals(day.getCloseTime())) {
                day.setOpenTime(openTime);
                day.setCloseTime(closeTime);
                day.bumpRevision();
                days.save(day);
            }
        });
    }

    public Map<String, Object> toView(OperatingDay day) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", day.getId());
        out.put("studioId", day.getStudioId());
        out.put("dayDate", day.getDayDate().toString());
        out.put("openTime", HHMM.format(day.getOpenTime()));
        out.put("closeTime", HHMM.format(day.getCloseTime()));
        out.put("nextTicketNumber", day.getNextTicketNumber());
        out.put("revision", day.getRevision());
        out.put("serverNow", nowInstant().toString());
        out.put("timezone", ClockConfig.STUDIO_ZONE.getId());
        return out;
    }
}
