package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.Account;
import com.favorifoto.queue.entity.CleaningTask;
import com.favorifoto.queue.entity.CleaningTaskStatus;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.AccountRepository;
import com.favorifoto.queue.repo.CleaningTaskRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.StudioRepository;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared server-persisted Cleaning Task scheduler driven by the injected GMT+7 Clock and Studio Operating Hours.
 */
@Service
public class CleaningService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    public static final Duration SNOOZE_DURATION = Duration.ofMinutes(20);

    private final CleaningTaskRepository tasks;
    private final StudioRepository studios;
    private final AccountRepository accounts;
    private final OperatingDayRepository days;
    private final OperatingDayService operatingDays;
    private final Clock clock;

    public CleaningService(
            CleaningTaskRepository tasks,
            StudioRepository studios,
            AccountRepository accounts,
            OperatingDayRepository days,
            OperatingDayService operatingDays,
            Clock clock) {
        this.tasks = tasks;
        this.studios = studios;
        this.accounts = accounts;
        this.days = days;
        this.operatingDays = operatingDays;
        this.clock = clock;
    }

    @Transactional
    public Map<String, Object> getStatus(AuthPrincipal caller) {
        Studio studio = requireStudio(caller.studioId());
        OperatingDay today = operatingDays.getOrCreateToday(caller.studioId());
        OperatingDay lockedDay = days.lockById(today.getId()).orElse(today);
        return evaluateAndBuild(studio, lockedDay, null);
    }

    @Transactional
    public Map<String, Object> snooze(AuthPrincipal caller) {
        Studio studio = requireStudio(caller.studioId());
        if (!studio.isCleaningEnabled()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLEANING_NOT_DUE",
                    "Lịch nhắc dọn dẹp tự động hiện đang tắt");
        }
        OperatingDay today = operatingDays.getOrCreateToday(caller.studioId());
        OperatingDay lockedDay = days.lockById(today.getId()).orElse(today);
        Instant now = clock.instant();

        Instant openInstant = toStudioInstant(lockedDay, lockedDay.getOpenTime());
        Instant closeInstant = toStudioInstant(lockedDay, lockedDay.getCloseTime());
        boolean withinHours = !now.isBefore(openInstant) && now.isBefore(closeInstant);

        if (!withinHours) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLEANING_NOT_DUE",
                    "Hiện chưa đến giờ dọn dẹp trong khung giờ hoạt động");
        }

        List<CleaningTask> dayTasks = tasks.findByStudioIdAndOperatingDayIdOrderByDueAtAscIdAsc(
                studio.getId(), lockedDay.getId());
        List<String> currentChecklist = StudioSettingsService.parseChecklistOrDefault(studio.getCleaningChecklistJson());

        CleaningTask active = ensureActiveTaskIfDue(studio, lockedDay, dayTasks, currentChecklist, now, openInstant, closeInstant);
        if (active == null || active.getStatus() != CleaningTaskStatus.DUE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "CLEANING_NOT_DUE",
                    "Hiện chưa có nhiệm vụ dọn dẹp nào đến hạn để hoãn");
        }

        active.setStatus(CleaningTaskStatus.SNOOZED);
        active.setSnoozedUntil(now.plus(SNOOZE_DURATION));
        tasks.saveAndFlush(active);

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(studio, lockedDay, true);
    }

    @Transactional
    public Map<String, Object> complete(AuthPrincipal caller, Long taskId, List<String> completedItemsRaw) {
        Studio studio = requireStudio(caller.studioId());
        OperatingDay today = operatingDays.getOrCreateToday(caller.studioId());
        OperatingDay lockedDay = days.lockById(today.getId()).orElse(today);
        Instant now = clock.instant();

        // Idempotent guard if client specifies a taskId that is already completed in this Studio
        if (taskId != null) {
            Optional<CleaningTask> explicit = tasks.findByIdAndStudioId(taskId, studio.getId());
            if (explicit.isPresent() && explicit.get().getStatus() == CleaningTaskStatus.DONE) {
                return evaluateAndBuild(studio, lockedDay, false);
            }
        }

        List<CleaningTask> dayTasks = tasks.findByStudioIdAndOperatingDayIdOrderByDueAtAscIdAsc(
                studio.getId(), lockedDay.getId());
        List<String> currentChecklist = StudioSettingsService.parseChecklistOrDefault(studio.getCleaningChecklistJson());
        List<String> snapshotItems = StudioSettingsService.sanitizeChecklist(completedItemsRaw);
        if (snapshotItems.isEmpty()) {
            snapshotItems = currentChecklist;
        }
        String snapshotJson = StudioSettingsService.serializeChecklist(snapshotItems);

        CleaningTask target = findActiveTask(dayTasks).orElse(null);
        if (target == null) {
            // Allow proactive completion logged during the Operating Day
            target = new CleaningTask();
            target.setStudioId(studio.getId());
            target.setOperatingDayId(lockedDay.getId());
            target.setDueAt(now);
        }

        target.setStatus(CleaningTaskStatus.DONE);
        target.setSnoozedUntil(null);
        target.setChecklistSnapshotJson(snapshotJson);
        target.setCompletedById(caller.accountId());
        target.setCompletedAt(now);
        tasks.saveAndFlush(target);

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(studio, lockedDay, true);
    }

    private Studio requireStudio(long studioId) {
        return studios.findById(studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));
    }

    private Map<String, Object> evaluateAndBuild(
            Studio studio,
            OperatingDay day,
            Boolean changed) {
        Instant now = clock.instant();
        Instant openInstant = toStudioInstant(day, day.getOpenTime());
        Instant closeInstant = toStudioInstant(day, day.getCloseTime());
        boolean withinHours = !now.isBefore(openInstant) && now.isBefore(closeInstant);
        boolean enabled = studio.isCleaningEnabled();

        List<String> currentChecklist = StudioSettingsService.parseChecklistOrDefault(studio.getCleaningChecklistJson());
        List<CleaningTask> dayTasks = new ArrayList<>(
                tasks.findByStudioIdAndOperatingDayIdOrderByDueAtAscIdAsc(studio.getId(), day.getId()));

        CleaningTask active = enabled ? findActiveTask(dayTasks).orElse(null) : null;

        // Promote elapsed SNOOZED tasks back to DUE during operating hours when enabled
        if (enabled && withinHours && active != null && active.getStatus() == CleaningTaskStatus.SNOOZED
                && active.getSnoozedUntil() != null && !now.isBefore(active.getSnoozedUntil())) {
            active.setStatus(CleaningTaskStatus.DUE);
            active.setSnoozedUntil(null);
            active.setChecklistSnapshotJson(StudioSettingsService.serializeChecklist(currentChecklist));
            tasks.saveAndFlush(active);
        }

        // Lazily create DUE task if interval has elapsed during operating hours when enabled
        if (enabled && withinHours && active == null) {
            CleaningTask created = ensureActiveTaskIfDue(studio, day, dayTasks, currentChecklist, now, openInstant, closeInstant);
            if (created != null) {
                active = created;
                dayTasks.add(created);
            }
        }

        String statusCode;
        boolean isDue;
        Instant nextDueAt = null;
        Instant snoozedUntil = null;

        if (!enabled) {
            statusCode = "DISABLED";
            isDue = false;
        } else if (!withinHours) {
            statusCode = "OUTSIDE_HOURS";
            isDue = false;
            if (now.isBefore(openInstant)) {
                Instant firstDue = openInstant.plus(Duration.ofMinutes(studio.getCleaningIntervalMinutes()));
                if (firstDue.isBefore(closeInstant)) {
                    nextDueAt = firstDue;
                }
            }
        } else if (active != null && active.getStatus() == CleaningTaskStatus.DUE) {
            statusCode = "DUE";
            isDue = true;
            nextDueAt = active.getDueAt();
        } else if (active != null && active.getStatus() == CleaningTaskStatus.SNOOZED) {
            statusCode = "SNOOZED";
            isDue = false;
            snoozedUntil = active.getSnoozedUntil();
            nextDueAt = active.getSnoozedUntil();
        } else {
            statusCode = "UPCOMING";
            isDue = false;
            Instant candidate = computeNextDueAt(studio, dayTasks, openInstant);
            if (candidate.isBefore(closeInstant)) {
                nextDueAt = candidate;
            }
        }

        // Resolve display names for completed history
        Map<Long, String> accountNames = new HashMap<>();
        for (Account acc : accounts.findByStudioIdOrderByCreatedAtAscIdAsc(studio.getId())) {
            accountNames.put(acc.getId(), acc.getDisplayName());
        }

        List<Map<String, Object>> history = new ArrayList<>();
        dayTasks.stream()
                .filter(t -> t.getStatus() == CleaningTaskStatus.DONE)
                .sorted(Comparator.comparing(
                                CleaningTask::getCompletedAt,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .reversed()
                        .thenComparing(Comparator.comparing(CleaningTask::getId).reversed()))
                .forEach(t -> {
                    Map<String, Object> h = new LinkedHashMap<>();
                    h.put("id", t.getId());
                    h.put("status", t.getStatus().name());
                    h.put("dueAt", t.getDueAt().toString());
                    h.put("dueTime", formatGmt7Time(t.getDueAt()));
                    h.put("completedById", t.getCompletedById());
                    h.put("completedByName", t.getCompletedById() != null ? accountNames.get(t.getCompletedById()) : null);
                    h.put("completedAt", t.getCompletedAt() != null ? t.getCompletedAt().toString() : null);
                    h.put("completedTime", t.getCompletedAt() != null ? formatGmt7Time(t.getCompletedAt()) : null);
                    h.put("checklist", StudioSettingsService.parseChecklistOrDefault(t.getChecklistSnapshotJson()));
                    history.add(h);
                });

        Map<String, Object> activeTaskView = null;
        if (enabled && withinHours && active != null) {
            activeTaskView = new LinkedHashMap<>();
            activeTaskView.put("id", active.getId());
            activeTaskView.put("status", active.getStatus().name());
            activeTaskView.put("dueAt", active.getDueAt().toString());
            activeTaskView.put("dueTime", formatGmt7Time(active.getDueAt()));
            activeTaskView.put("snoozedUntil", active.getSnoozedUntil() != null ? active.getSnoozedUntil().toString() : null);
            activeTaskView.put("snoozedUntilTime", active.getSnoozedUntil() != null ? formatGmt7Time(active.getSnoozedUntil()) : null);
            activeTaskView.put("checklist", currentChecklist);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        if (changed != null) {
            out.put("ok", true);
            out.put("changed", changed);
        }
        out.put("operatingDayId", day.getId());
        out.put("dayDate", day.getDayDate().toString());
        out.put("timezone", ClockConfig.STUDIO_ZONE.getId());
        out.put("serverNow", now.toString());
        out.put("revision", day.getRevision());
        out.put("openTime", HHMM.format(day.getOpenTime()));
        out.put("closeTime", HHMM.format(day.getCloseTime()));
        out.put("withinOperatingHours", withinHours);
        out.put("enabled", enabled);
        out.put("intervalMinutes", studio.getCleaningIntervalMinutes());
        out.put("checklist", currentChecklist);
        out.put("status", statusCode);
        out.put("isDue", isDue);
        out.put("nextDueAt", nextDueAt != null ? nextDueAt.toString() : null);
        out.put("nextDueTime", nextDueAt != null ? formatGmt7Time(nextDueAt) : null);
        out.put("snoozedUntil", snoozedUntil != null ? snoozedUntil.toString() : null);
        out.put("snoozedUntilTime", snoozedUntil != null ? formatGmt7Time(snoozedUntil) : null);
        out.put("activeTask", activeTaskView);
        out.put("history", history);
        return out;
    }

    private CleaningTask ensureActiveTaskIfDue(
            Studio studio,
            OperatingDay day,
            List<CleaningTask> dayTasks,
            List<String> currentChecklist,
            Instant now,
            Instant openInstant,
            Instant closeInstant) {
        Optional<CleaningTask> existing = findActiveTask(dayTasks);
        if (existing.isPresent()) {
            CleaningTask t = existing.get();
            if (t.getStatus() == CleaningTaskStatus.SNOOZED
                    && t.getSnoozedUntil() != null
                    && !now.isBefore(t.getSnoozedUntil())) {
                t.setStatus(CleaningTaskStatus.DUE);
                t.setSnoozedUntil(null);
                tasks.saveAndFlush(t);
            }
            return t;
        }

        Instant dueAt = computeNextDueAt(studio, dayTasks, openInstant);
        if (!now.isBefore(dueAt) && dueAt.isBefore(closeInstant)) {
            CleaningTask created = new CleaningTask();
            created.setStudioId(studio.getId());
            created.setOperatingDayId(day.getId());
            created.setDueAt(dueAt);
            created.setStatus(CleaningTaskStatus.DUE);
            created.setChecklistSnapshotJson(StudioSettingsService.serializeChecklist(currentChecklist));
            return tasks.saveAndFlush(created);
        }
        return null;
    }

    private static Optional<CleaningTask> findActiveTask(List<CleaningTask> dayTasks) {
        return dayTasks.stream()
                .filter(t -> t.getStatus() == CleaningTaskStatus.DUE || t.getStatus() == CleaningTaskStatus.SNOOZED)
                .findFirst();
    }

    private static Instant computeNextDueAt(Studio studio, List<CleaningTask> dayTasks, Instant openInstant) {
        Instant anchor = dayTasks.stream()
                .filter(t -> t.getStatus() == CleaningTaskStatus.DONE && t.getCompletedAt() != null)
                .map(CleaningTask::getCompletedAt)
                .max(Comparator.naturalOrder())
                .orElse(openInstant);
        return anchor.plus(Duration.ofMinutes(studio.getCleaningIntervalMinutes()));
    }

    private static Instant toStudioInstant(OperatingDay day, java.time.LocalTime time) {
        return ZonedDateTime.of(day.getDayDate(), time, ClockConfig.STUDIO_ZONE).toInstant();
    }

    private static String formatGmt7Time(Instant instant) {
        return HHMM.format(instant.atZone(ClockConfig.STUDIO_ZONE));
    }
}
