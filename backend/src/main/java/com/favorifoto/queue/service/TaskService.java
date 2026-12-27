package com.favorifoto.queue.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.Account;
import com.favorifoto.queue.entity.AccountRole;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.StudioTask;
import com.favorifoto.queue.entity.StudioTaskCompletion;
import com.favorifoto.queue.entity.StudioTaskStatus;
import com.favorifoto.queue.entity.TaskTag;
import com.favorifoto.queue.repo.AccountRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.StudioTaskCompletionRepository;
import com.favorifoto.queue.repo.StudioTaskRepository;
import com.favorifoto.queue.repo.TaskTagRepository;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generalized Studio Task management: single colored Task Tag, Staff assignment,
 * interactive per-item todo checklist, optional repeating reminder toggle (None / 30m / 60m / 2h / 4h),
 * targeted Staff due reminders, 20-minute snooze, and daily completion history.
 */
@Service
public class TaskService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    public static final Duration SNOOZE_DURATION = Duration.ofMinutes(20);
    public static final int MIN_REMINDER_INTERVAL = 15;
    public static final int MAX_REMINDER_INTERVAL = 720;
    public static final int MAX_TITLE_LENGTH = 160;
    public static final int MAX_CHECKLIST_ITEMS = 30;
    public static final int MAX_CHECKLIST_ITEM_LENGTH = 160;

    private static final ObjectMapper OM = new ObjectMapper();
    private static final TypeReference<List<ChecklistItem>> CHECKLIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    public record ChecklistItem(String id, String label, boolean checked) {}

    public record CreateTaskInput(
            String title,
            Long tagId,
            Long assignedAccountId,
            String dueTime,
            boolean reminderEnabled,
            Integer reminderIntervalMinutes,
            List<String> checklist) {}

    public record UpdateTaskInput(
            String title,
            boolean hasTagId,
            Long tagId,
            boolean hasAssignedAccountId,
            Long assignedAccountId,
            boolean hasDueTime,
            String dueTime,
            Boolean reminderEnabled,
            boolean hasReminderIntervalMinutes,
            Integer reminderIntervalMinutes,
            List<ChecklistItem> checklist) {}

    private final StudioTaskRepository tasks;
    private final StudioTaskCompletionRepository completions;
    private final TaskTagRepository tags;
    private final AccountRepository accounts;
    private final OperatingDayRepository days;
    private final OperatingDayService operatingDays;
    private final TaskTagService tagService;
    private final Clock clock;

    public TaskService(
            StudioTaskRepository tasks,
            StudioTaskCompletionRepository completions,
            TaskTagRepository tags,
            AccountRepository accounts,
            OperatingDayRepository days,
            OperatingDayService operatingDays,
            TaskTagService tagService,
            Clock clock) {
        this.tasks = tasks;
        this.completions = completions;
        this.tags = tags;
        this.accounts = accounts;
        this.days = days;
        this.operatingDays = operatingDays;
        this.tagService = tagService;
        this.clock = clock;
    }

    @Transactional
    public Map<String, Object> getBoard(AuthPrincipal caller) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        return evaluateAndBuild(caller, lockedDay, null, null);
    }

    @Transactional
    public Map<String, Object> createTask(AuthPrincipal caller, CreateTaskInput input) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        Instant now = clock.instant();

        String title = validateTitle(input.title());
        Long tagId = validateTagId(caller.studioId(), input.tagId());
        Account assignee = resolveAssignee(caller.studioId(), input.assignedAccountId());
        LocalTime dueTime = parseOptionalDueTime(input.dueTime(), lockedDay);
        Integer interval = validateInterval(input.reminderIntervalMinutes());

        List<ChecklistItem> checklist = new ArrayList<>();
        if (input.checklist() != null) {
            for (String raw : input.checklist()) {
                String label = sanitizeLabel(raw);
                if (label != null) {
                    checklist.add(new ChecklistItem(newItemId(), label, false));
                    if (checklist.size() >= MAX_CHECKLIST_ITEMS) break;
                }
            }
        }

        StudioTask task = new StudioTask();
        task.setStudioId(caller.studioId());
        task.setOperatingDayId(lockedDay.getId());
        task.setTitle(title);
        task.setTagId(tagId);
        task.setAssignedAccountId(assignee != null ? assignee.getId() : null);
        task.setAssignedDisplayName(assignee != null ? assignee.getDisplayName() : null);
        task.setDueTime(dueTime);
        task.setReminderEnabled(input.reminderEnabled());
        task.setReminderIntervalMinutes(interval);
        task.setChecklistJson(serializeChecklist(checklist));
        task.setStatus(StudioTaskStatus.OPEN);
        task.setCreatedById(caller.accountId());
        task.setCreatedAt(now);

        if (input.reminderEnabled() && interval != null) {
            Instant openInstant = toStudioInstant(lockedDay, lockedDay.getOpenTime());
            Instant anchor = now.isBefore(openInstant) ? openInstant : now;
            task.setNextRemindAt(anchor.plus(Duration.ofMinutes(interval)));
        } else {
            task.setNextRemindAt(null);
        }
        task.setSnoozedUntil(null);

        task = tasks.saveAndFlush(task);
        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    @Transactional
    public Map<String, Object> updateTask(AuthPrincipal caller, long taskId, UpdateTaskInput input) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);
        Instant now = clock.instant();

        if (input.title() != null) {
            task.setTitle(validateTitle(input.title()));
        }
        if (input.hasTagId()) {
            task.setTagId(validateTagId(caller.studioId(), input.tagId()));
        }
        if (input.hasAssignedAccountId()) {
            Account assignee = resolveAssignee(caller.studioId(), input.assignedAccountId());
            task.setAssignedAccountId(assignee != null ? assignee.getId() : null);
            task.setAssignedDisplayName(assignee != null ? assignee.getDisplayName() : null);
        }
        if (input.hasDueTime()) {
            task.setDueTime(parseOptionalDueTime(input.dueTime(), lockedDay));
        }

        boolean prevEnabled = task.isReminderEnabled();
        Integer prevInterval = task.getReminderIntervalMinutes();

        boolean nextEnabled = input.reminderEnabled() != null ? input.reminderEnabled() : prevEnabled;
        Integer nextInterval = input.hasReminderIntervalMinutes()
                ? validateInterval(input.reminderIntervalMinutes())
                : prevInterval;

        task.setReminderEnabled(nextEnabled);
        task.setReminderIntervalMinutes(nextInterval);

        boolean reminderChanged = (nextEnabled != prevEnabled)
                || (nextInterval == null ? prevInterval != null : !nextInterval.equals(prevInterval));

        if (!nextEnabled || nextInterval == null) {
            task.setNextRemindAt(null);
            task.setSnoozedUntil(null);
        } else if (reminderChanged && task.getStatus() == StudioTaskStatus.OPEN) {
            Instant openInstant = toStudioInstant(lockedDay, lockedDay.getOpenTime());
            Instant anchor = now.isBefore(openInstant) ? openInstant : now;
            task.setNextRemindAt(anchor.plus(Duration.ofMinutes(nextInterval)));
            task.setSnoozedUntil(null);
        }

        if (input.checklist() != null) {
            List<ChecklistItem> sanitized = new ArrayList<>();
            for (ChecklistItem item : input.checklist()) {
                if (item == null) continue;
                String label = sanitizeLabel(item.label());
                if (label == null) continue;
                String id = (item.id() == null || item.id().isBlank()) ? newItemId() : item.id().trim();
                sanitized.add(new ChecklistItem(id, label, item.checked()));
                if (sanitized.size() >= MAX_CHECKLIST_ITEMS) break;
            }
            task.setChecklistJson(serializeChecklist(sanitized));
        }

        tasks.saveAndFlush(task);
        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    @Transactional
    public Map<String, Object> deleteTask(AuthPrincipal caller, long taskId) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);

        tasks.delete(task);
        tasks.flush();

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, null);
    }

    @Transactional
    public Map<String, Object> addChecklistItem(AuthPrincipal caller, long taskId, String labelRaw) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);

        String label = sanitizeLabel(labelRaw);
        if (label == null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "CHECKLIST_ITEM_REQUIRED",
                    "Vui lòng nhập nội dung đầu việc");
        }
        List<ChecklistItem> items = new ArrayList<>(parseChecklist(task.getChecklistJson()));
        if (items.size() >= MAX_CHECKLIST_ITEMS) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "CHECKLIST_LIMIT_REACHED",
                    Map.of("max", MAX_CHECKLIST_ITEMS),
                    "Danh sách đầu việc đã đạt giới hạn tối đa");
        }
        items.add(new ChecklistItem(newItemId(), label, false));
        task.setChecklistJson(serializeChecklist(items));
        tasks.saveAndFlush(task);

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    @Transactional
    public Map<String, Object> removeChecklistItem(AuthPrincipal caller, long taskId, String itemId) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);

        List<ChecklistItem> items = new ArrayList<>(parseChecklist(task.getChecklistJson()));
        boolean removed = items.removeIf(i -> i.id().equals(itemId));
        if (!removed) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "CHECKLIST_ITEM_NOT_FOUND",
                    "Không tìm thấy đầu việc trong danh sách");
        }
        task.setChecklistJson(serializeChecklist(items));
        tasks.saveAndFlush(task);

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    @Transactional
    public Map<String, Object> toggleChecklistItem(AuthPrincipal caller, long taskId, String itemId, Boolean checkedOverride) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);
        requireCanActOnTask(caller, task);

        List<ChecklistItem> items = new ArrayList<>(parseChecklist(task.getChecklistJson()));
        boolean found = false;
        for (int i = 0; i < items.size(); i++) {
            ChecklistItem current = items.get(i);
            if (current.id().equals(itemId)) {
                boolean nextChecked = checkedOverride != null ? checkedOverride : !current.checked();
                items.set(i, new ChecklistItem(current.id(), current.label(), nextChecked));
                found = true;
                break;
            }
        }
        if (!found) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "CHECKLIST_ITEM_NOT_FOUND",
                    "Không tìm thấy đầu việc trong danh sách");
        }

        task.setChecklistJson(serializeChecklist(items));
        tasks.saveAndFlush(task);

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    @Transactional
    public Map<String, Object> completeTask(AuthPrincipal caller, long taskId) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);
        requireCanActOnTask(caller, task);

        if (task.getStatus() == StudioTaskStatus.DONE) {
            return evaluateAndBuild(caller, lockedDay, false, task.getId());
        }

        Instant now = clock.instant();
        TaskTag tag = task.getTagId() != null
                ? tags.findByIdAndStudioId(task.getTagId(), caller.studioId()).orElse(null)
                : null;

        List<ChecklistItem> currentItems = parseChecklist(task.getChecklistJson());
        List<String> snapshotLabels = new ArrayList<>();
        for (ChecklistItem item : currentItems) {
            if (item.checked()) {
                snapshotLabels.add(item.label());
            }
        }
        if (snapshotLabels.isEmpty()) {
            for (ChecklistItem item : currentItems) {
                snapshotLabels.add(item.label());
            }
        }

        StudioTaskCompletion completion = new StudioTaskCompletion();
        completion.setStudioId(caller.studioId());
        completion.setOperatingDayId(lockedDay.getId());
        completion.setTaskId(task.getId());
        completion.setTaskTitle(task.getTitle());
        completion.setTagName(tag != null ? tag.getName() : null);
        completion.setTagColor(tag != null ? tag.getColor() : null);
        completion.setChecklistSnapshotJson(serializeStringList(snapshotLabels));
        completion.setCompletedById(caller.accountId());
        completion.setCompletedByName(caller.displayName());
        completion.setCompletedAt(now);
        completions.saveAndFlush(completion);

        if (task.isReminderEnabled() && task.getReminderIntervalMinutes() != null) {
            // Repeating reminder cycle: clear ticks for the next cycle and schedule next reminder
            List<ChecklistItem> reset = new ArrayList<>();
            for (ChecklistItem item : currentItems) {
                reset.add(new ChecklistItem(item.id(), item.label(), false));
            }
            task.setChecklistJson(serializeChecklist(reset));
            task.setSnoozedUntil(null);
            task.setNextRemindAt(now.plus(Duration.ofMinutes(task.getReminderIntervalMinutes())));
            task.setStatus(StudioTaskStatus.OPEN);
        } else {
            // Non-repeating daily task: mark Done for the day
            List<ChecklistItem> checkedAll = new ArrayList<>();
            for (ChecklistItem item : currentItems) {
                checkedAll.add(new ChecklistItem(item.id(), item.label(), true));
            }
            task.setChecklistJson(serializeChecklist(checkedAll));
            task.setStatus(StudioTaskStatus.DONE);
            task.setSnoozedUntil(null);
            task.setNextRemindAt(null);
        }

        tasks.saveAndFlush(task);
        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    @Transactional
    public Map<String, Object> snoozeTask(AuthPrincipal caller, long taskId) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);
        requireCanActOnTask(caller, task);

        Instant now = clock.instant();
        Instant openInstant = toStudioInstant(lockedDay, lockedDay.getOpenTime());
        Instant closeInstant = toStudioInstant(lockedDay, lockedDay.getCloseTime());
        boolean withinHours = !now.isBefore(openInstant) && now.isBefore(closeInstant);

        promoteSnoozeIfElapsed(task, now);
        String state = computeReminderState(task, now, withinHours);
        if (!"DUE".equals(state)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "TASK_NOT_DUE",
                    "Công việc này hiện chưa đến hạn nhắc để hoãn");
        }

        task.setSnoozedUntil(now.plus(SNOOZE_DURATION));
        tasks.saveAndFlush(task);

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    @Transactional
    public Map<String, Object> reopenTask(AuthPrincipal caller, long taskId) {
        tagService.ensureDefaultTagsSeeded(caller.studioId());
        OperatingDay lockedDay = operatingDays.getOrCreateAndLockToday(caller.studioId());
        StudioTask task = requireTask(caller.studioId(), taskId);
        Instant now = clock.instant();

        List<ChecklistItem> reset = new ArrayList<>();
        for (ChecklistItem item : parseChecklist(task.getChecklistJson())) {
            reset.add(new ChecklistItem(item.id(), item.label(), false));
        }
        task.setChecklistJson(serializeChecklist(reset));
        task.setStatus(StudioTaskStatus.OPEN);
        task.setSnoozedUntil(null);

        if (task.isReminderEnabled() && task.getReminderIntervalMinutes() != null) {
            Instant openInstant = toStudioInstant(lockedDay, lockedDay.getOpenTime());
            Instant anchor = now.isBefore(openInstant) ? openInstant : now;
            task.setNextRemindAt(anchor.plus(Duration.ofMinutes(task.getReminderIntervalMinutes())));
        } else {
            task.setNextRemindAt(null);
        }

        tasks.saveAndFlush(task);
        lockedDay.bumpRevision();
        days.save(lockedDay);

        return evaluateAndBuild(caller, lockedDay, true, task.getId());
    }

    // ---- Internal evaluation & serialization ---------------------------------------------------------

    private Map<String, Object> evaluateAndBuild(
            AuthPrincipal caller,
            OperatingDay day,
            Boolean changed,
            Long focusTaskId) {
        Instant now = clock.instant();
        Instant openInstant = toStudioInstant(day, day.getOpenTime());
        Instant closeInstant = toStudioInstant(day, day.getCloseTime());
        boolean withinHours = !now.isBefore(openInstant) && now.isBefore(closeInstant);

        List<TaskTag> studioTags = tags.findByStudioIdOrderByIdAsc(caller.studioId());
        Map<Long, TaskTag> tagById = new HashMap<>();
        List<Map<String, Object>> tagViews = new ArrayList<>();
        for (TaskTag tag : studioTags) {
            tagById.put(tag.getId(), tag);
            tagViews.add(TaskTagService.toView(tag));
        }

        List<Account> studioAccounts = accounts.findByStudioIdOrderByCreatedAtAscIdAsc(caller.studioId());
        Map<Long, Account> accountById = new HashMap<>();
        List<Map<String, Object>> assignableStaff = new ArrayList<>();
        for (Account acc : studioAccounts) {
            accountById.put(acc.getId(), acc);
            if (acc.isActive() && acc.getRole() == AccountRole.STAFF) {
                Map<String, Object> sm = new LinkedHashMap<>();
                sm.put("id", acc.getId());
                sm.put("displayName", acc.getDisplayName());
                sm.put("loginId", acc.getLoginId());
                sm.put("role", acc.getRole().name());
                assignableStaff.add(sm);
            }
        }

        List<StudioTask> dayTasks = tasks.findByStudioIdAndOperatingDayIdOrderByIdAsc(
                caller.studioId(), day.getId());

        List<Map<String, Object>> taskViews = new ArrayList<>();
        List<Map<String, Object>> myDueTasks = new ArrayList<>();
        Map<String, Object> focusTask = null;

        for (StudioTask t : dayTasks) {
            if (promoteSnoozeIfElapsed(t, now)) {
                tasks.saveAndFlush(t);
            }
            Map<String, Object> view = toTaskView(t, caller, day, now, closeInstant, withinHours, tagById, accountById);
            taskViews.add(view);
            if (Boolean.TRUE.equals(view.get("isDueForMe"))) {
                myDueTasks.add(view);
            }
            if (focusTaskId != null && focusTaskId.equals(t.getId())) {
                focusTask = view;
            }
        }

        List<Map<String, Object>> historyViews = new ArrayList<>();
        for (StudioTaskCompletion c : completions.findByStudioIdAndOperatingDayIdOrderByCompletedAtDescIdDesc(
                caller.studioId(), day.getId())) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("id", c.getId());
            h.put("taskId", c.getTaskId());
            h.put("taskTitle", c.getTaskTitle());
            h.put("tagName", c.getTagName());
            h.put("tagColor", c.getTagColor());
            h.put("checklist", parseStringList(c.getChecklistSnapshotJson()));
            h.put("completedById", c.getCompletedById());
            String name = c.getCompletedByName();
            if ((name == null || name.isBlank()) && c.getCompletedById() != null && accountById.containsKey(c.getCompletedById())) {
                name = accountById.get(c.getCompletedById()).getDisplayName();
            }
            h.put("completedByName", name);
            h.put("completedAt", c.getCompletedAt().toString());
            h.put("completedTime", formatGmt7Time(c.getCompletedAt()));
            historyViews.add(h);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        if (changed != null) {
            out.put("ok", true);
            out.put("changed", changed);
        }
        if (focusTask != null) {
            out.put("task", focusTask);
        }
        out.put("operatingDayId", day.getId());
        out.put("dayDate", day.getDayDate().toString());
        out.put("timezone", ClockConfig.STUDIO_ZONE.getId());
        out.put("serverNow", now.toString());
        out.put("revision", day.getRevision());
        out.put("openTime", HHMM.format(day.getOpenTime()));
        out.put("closeTime", HHMM.format(day.getCloseTime()));
        out.put("withinOperatingHours", withinHours);
        out.put("tags", tagViews);
        out.put("assignableStaff", assignableStaff);
        out.put("tasks", taskViews);
        out.put("myDueTasks", myDueTasks);
        out.put("hasMyDue", !myDueTasks.isEmpty());
        out.put("history", historyViews);
        return out;
    }

    private Map<String, Object> toTaskView(
            StudioTask task,
            AuthPrincipal caller,
            OperatingDay day,
            Instant now,
            Instant closeInstant,
            boolean withinHours,
            Map<Long, TaskTag> tagById,
            Map<Long, Account> accountById) {
        TaskTag tag = task.getTagId() != null ? tagById.get(task.getTagId()) : null;
        String assigneeName = task.getAssignedDisplayName();
        if (task.getAssignedAccountId() != null && accountById.containsKey(task.getAssignedAccountId())) {
            assigneeName = accountById.get(task.getAssignedAccountId()).getDisplayName();
        }

        String reminderState = computeReminderState(task, now, withinHours);
        boolean isDue = "DUE".equals(reminderState);
        boolean isDueForMe = isDue && isTargetForReminder(caller, task);
        boolean canAct = canActOnTask(caller, task);

        LocalTime effectiveDue = task.getDueTime() != null ? task.getDueTime() : day.getCloseTime();
        Instant effectiveDueInstant = toStudioInstant(day, effectiveDue);
        boolean isOverdue = task.getStatus() == StudioTaskStatus.OPEN && now.isAfter(effectiveDueInstant);

        Instant displayNextRemind = null;
        if ("SNOOZED".equals(reminderState)) {
            displayNextRemind = task.getSnoozedUntil();
        } else if (("UPCOMING".equals(reminderState) || "OUTSIDE_HOURS".equals(reminderState) || "DUE".equals(reminderState))
                && task.getNextRemindAt() != null
                && task.getNextRemindAt().isBefore(closeInstant)) {
            displayNextRemind = task.getNextRemindAt();
        }

        List<ChecklistItem> items = parseChecklist(task.getChecklistJson());
        List<Map<String, Object>> itemViews = new ArrayList<>();
        int checkedCount = 0;
        for (ChecklistItem item : items) {
            if (item.checked()) checkedCount++;
            Map<String, Object> iv = new LinkedHashMap<>();
            iv.put("id", item.id());
            iv.put("label", item.label());
            iv.put("checked", item.checked());
            itemViews.add(iv);
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", task.getId());
        m.put("operatingDayId", task.getOperatingDayId());
        m.put("title", task.getTitle());
        m.put("tagId", tag != null ? tag.getId() : null);
        m.put("tagName", tag != null ? tag.getName() : null);
        m.put("tagColor", tag != null ? tag.getColor() : null);
        m.put("assignedAccountId", task.getAssignedAccountId());
        m.put("assignedDisplayName", assigneeName);
        m.put("dueTime", task.getDueTime() != null ? HHMM.format(task.getDueTime()) : null);
        m.put("effectiveDueTime", HHMM.format(effectiveDue));
        m.put("isOverdue", isOverdue);
        m.put("reminderEnabled", task.isReminderEnabled());
        m.put("reminderIntervalMinutes", task.getReminderIntervalMinutes());
        m.put("reminderState", reminderState);
        m.put("isDue", isDue);
        m.put("isDueForMe", isDueForMe);
        m.put("nextRemindAt", displayNextRemind != null ? displayNextRemind.toString() : null);
        m.put("nextRemindTime", displayNextRemind != null ? formatGmt7Time(displayNextRemind) : null);
        m.put("snoozedUntil", task.getSnoozedUntil() != null ? task.getSnoozedUntil().toString() : null);
        m.put("snoozedUntilTime", task.getSnoozedUntil() != null ? formatGmt7Time(task.getSnoozedUntil()) : null);
        m.put("checklist", itemViews);
        m.put("completedItemsCount", checkedCount);
        m.put("totalItemsCount", items.size());
        m.put("status", task.getStatus().name());
        m.put("canAct", canAct);
        m.put("createdById", task.getCreatedById());
        m.put("createdAt", task.getCreatedAt() != null ? task.getCreatedAt().toString() : null);
        return m;
    }

    private static boolean promoteSnoozeIfElapsed(StudioTask task, Instant now) {
        if (task.getSnoozedUntil() != null && !now.isBefore(task.getSnoozedUntil())) {
            task.setSnoozedUntil(null);
            return true;
        }
        return false;
    }

    private static String computeReminderState(StudioTask task, Instant now, boolean withinHours) {
        if (task.getStatus() == StudioTaskStatus.DONE) {
            return "DONE";
        }
        if (!task.isReminderEnabled() || task.getReminderIntervalMinutes() == null) {
            return "OFF";
        }
        if (!withinHours) {
            return "OUTSIDE_HOURS";
        }
        if (task.getSnoozedUntil() != null && now.isBefore(task.getSnoozedUntil())) {
            return "SNOOZED";
        }
        if (task.getNextRemindAt() != null && !now.isBefore(task.getNextRemindAt())) {
            return "DUE";
        }
        return "UPCOMING";
    }

    private static boolean isTargetForReminder(AuthPrincipal caller, StudioTask task) {
        if (task.getAssignedAccountId() != null) {
            return task.getAssignedAccountId().equals(caller.accountId());
        }
        return caller.isStaff();
    }

    private static boolean canActOnTask(AuthPrincipal caller, StudioTask task) {
        if (caller.isAdmin()) {
            return true;
        }
        return task.getAssignedAccountId() == null || task.getAssignedAccountId().equals(caller.accountId());
    }

    private static void requireCanActOnTask(AuthPrincipal caller, StudioTask task) {
        if (!canActOnTask(caller, task)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "TASK_ASSIGNED_TO_OTHER",
                    "Công việc này được giao cho nhân viên khác");
        }
    }

    private StudioTask requireTask(long studioId, long taskId) {
        return tasks.findByIdAndStudioId(taskId, studioId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "TASK_NOT_FOUND", "Không tìm thấy công việc"));
    }

    private Long validateTagId(long studioId, Long tagId) {
        if (tagId == null) return null;
        return tags.findByIdAndStudioId(tagId, studioId)
                .map(TaskTag::getId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "TAG_NOT_FOUND", "Không tìm thấy nhãn công việc"));
    }

    private Account resolveAssignee(long studioId, Long assignedAccountId) {
        if (assignedAccountId == null) return null;
        Account acc = accounts.findByIdAndStudioId(assignedAccountId, studioId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản trong Studio này"));
        if (!acc.isActive()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "ACCOUNT_INACTIVE", "Tài khoản này đang bị tạm khóa");
        }
        return acc;
    }

    private static String validateTitle(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_TITLE_LENGTH) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "TASK_TITLE_REQUIRED",
                    "Vui lòng nhập tên công việc hợp lệ");
        }
        return trimmed;
    }

    private static Integer validateInterval(Integer minutes) {
        if (minutes == null) return null;
        if (minutes < MIN_REMINDER_INTERVAL || minutes > MAX_REMINDER_INTERVAL) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_REMINDER_INTERVAL",
                    Map.of("min", MIN_REMINDER_INTERVAL, "max", MAX_REMINDER_INTERVAL),
                    "Chu kỳ nhắc cần từ 15 đến 720 phút");
        }
        return minutes;
    }

    private static LocalTime parseOptionalDueTime(String raw, OperatingDay day) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim();
        if (!s.matches("^([01]\\d|2[0-3]):[0-5]\\d$")) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DUE_TIME",
                    "Giờ hoàn thành không hợp lệ (HH:mm)");
        }
        LocalTime time;
        try {
            time = LocalTime.parse(s, HHMM);
        } catch (DateTimeParseException e) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DUE_TIME",
                    "Giờ hoàn thành không hợp lệ (HH:mm)");
        }
        if (time.isBefore(day.getOpenTime()) || time.isAfter(day.getCloseTime())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DUE_TIME",
                    "Giờ hoàn thành cần nằm trong khung giờ hoạt động của Studio");
        }
        return time;
    }

    private static String sanitizeLabel(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > MAX_CHECKLIST_ITEM_LENGTH) {
            return trimmed.substring(0, MAX_CHECKLIST_ITEM_LENGTH);
        }
        return trimmed;
    }

    private static String newItemId() {
        return "i-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public static List<ChecklistItem> parseChecklist(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<ChecklistItem> parsed = OM.readValue(json, CHECKLIST_TYPE);
            return parsed != null ? parsed : List.of();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public static String serializeChecklist(List<ChecklistItem> items) {
        try {
            return OM.writeValueAsString(items == null ? List.of() : items);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize task checklist", e);
        }
    }

    public static List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> parsed = OM.readValue(json, STRING_LIST);
            return parsed != null ? parsed : List.of();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public static String serializeStringList(List<String> items) {
        try {
            return OM.writeValueAsString(items == null ? List.of() : items);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize completion checklist snapshot", e);
        }
    }

    private static Instant toStudioInstant(OperatingDay day, LocalTime time) {
        return ZonedDateTime.of(day.getDayDate(), time, ClockConfig.STUDIO_ZONE).toInstant();
    }

    private static String formatGmt7Time(Instant instant) {
        return HHMM.format(instant.atZone(ClockConfig.STUDIO_ZONE));
    }
}
