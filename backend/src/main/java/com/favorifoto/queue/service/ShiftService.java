package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.entity.Account;
import com.favorifoto.queue.entity.AccountRole;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Shift;
import com.favorifoto.queue.entity.ShiftAction;
import com.favorifoto.queue.repo.AccountRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.ShiftRepository;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages GMT+7 Shift clock-in/out events per Studio & Operating Day and derives live on-duty Staff state.
 */
@Service
public class ShiftService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final ShiftRepository shifts;
    private final AccountRepository accounts;
    private final OperatingDayRepository days;
    private final OperatingDayService operatingDays;
    private final Clock clock;

    public ShiftService(
            ShiftRepository shifts,
            AccountRepository accounts,
            OperatingDayRepository days,
            OperatingDayService operatingDays,
            Clock clock) {
        this.shifts = shifts;
        this.accounts = accounts;
        this.days = days;
        this.operatingDays = operatingDays;
        this.clock = clock;
    }

    @Transactional
    public Map<String, Object> getToday(AuthPrincipal caller) {
        OperatingDay day = operatingDays.getOrCreateToday(caller.studioId());
        return buildTodayView(caller, day, null, null);
    }

    @Transactional
    public Map<String, Object> recordShift(AuthPrincipal caller, Long requestedAccountId, String actionRaw) {
        ShiftAction action = parseAction(actionRaw);

        // STAFF role always records for themselves; OWNER_ADMIN / CO_ADMIN may record for any account in their Studio.
        long targetAccountId;
        if (caller.role() == AccountRole.STAFF) {
            targetAccountId = caller.accountId();
        } else {
            targetAccountId = requestedAccountId != null ? requestedAccountId : caller.accountId();
        }

        Account target = accounts.findByIdAndStudioId(targetAccountId, caller.studioId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "ACCOUNT_NOT_FOUND",
                        "Không tìm thấy tài khoản trong Studio này"));

        if (action == ShiftAction.IN && !target.isActive()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "ACCOUNT_INACTIVE",
                    "Tài khoản đã bị vô hiệu hóa nên không thể vào ca");
        }

        OperatingDay today = operatingDays.getOrCreateToday(caller.studioId());
        OperatingDay lockedDay = days.lockById(today.getId()).orElse(today);

        Optional<Shift> latestOpt = shifts.findTopByStudioIdAndOperatingDayIdAndAccountIdOrderByRecordedAtDescIdDesc(
                caller.studioId(), lockedDay.getId(), target.getId());

        boolean currentlyOnDuty = latestOpt.map(s -> s.getAction() == ShiftAction.IN).orElse(false);

        // Idempotent no-ops do not insert duplicate rows or churn OperatingDay revision.
        if ((action == ShiftAction.IN && currentlyOnDuty) || (action == ShiftAction.OUT && !currentlyOnDuty)) {
            return buildTodayView(caller, lockedDay, false, null);
        }

        Instant now = clock.instant();
        Shift created = new Shift();
        created.setStudioId(caller.studioId());
        created.setOperatingDayId(lockedDay.getId());
        created.setAccountId(target.getId());
        created.setStaffDisplayName(target.getDisplayName());
        created.setAction(action);
        created.setRecordedById(caller.accountId());
        created.setRecordedAt(now);
        shifts.saveAndFlush(created);

        lockedDay.bumpRevision();
        days.save(lockedDay);

        return buildTodayView(caller, lockedDay, true, created);
    }

    private static ShiftAction parseAction(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SHIFT_ACTION",
                    "Thao tác chấm công phải là IN hoặc OUT");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("IN".equals(normalized)) return ShiftAction.IN;
        if ("OUT".equals(normalized)) return ShiftAction.OUT;
        throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_SHIFT_ACTION",
                "Thao tác chấm công phải là IN hoặc OUT");
    }

    private Map<String, Object> buildTodayView(
            AuthPrincipal caller,
            OperatingDay day,
            Boolean changed,
            Shift createdEvent) {
        Instant now = clock.instant();
        long studioId = caller.studioId();

        List<Account> studioAccounts = accounts.findByStudioIdOrderByCreatedAtAscIdAsc(studioId);
        Map<Long, Account> accountById = new HashMap<>();
        for (Account acc : studioAccounts) {
            accountById.put(acc.getId(), acc);
        }

        List<Shift> dayShifts = shifts.findByStudioIdAndOperatingDayIdOrderByRecordedAtAscIdAsc(studioId, day.getId());

        // Derive per-account live state and worked minutes chronologically
        Map<Long, Shift> latestByAccount = new HashMap<>();
        Map<Long, Instant> openInAt = new HashMap<>();
        Map<Long, Long> workedSecondsByAccount = new HashMap<>();

        for (Shift s : dayShifts) {
            if (s.getAccountId() == null) {
                continue;
            }
            latestByAccount.put(s.getAccountId(), s);
            if (s.getAction() == ShiftAction.IN) {
                openInAt.putIfAbsent(s.getAccountId(), s.getRecordedAt());
            } else if (s.getAction() == ShiftAction.OUT) {
                Instant start = openInAt.remove(s.getAccountId());
                if (start != null && !s.getRecordedAt().isBefore(start)) {
                    workedSecondsByAccount.merge(
                            s.getAccountId(),
                            Duration.between(start, s.getRecordedAt()).getSeconds(),
                            Long::sum);
                }
            }
        }
        // Add ongoing shift time up to serverNow
        for (Map.Entry<Long, Instant> entry : openInAt.entrySet()) {
            Instant start = entry.getValue();
            if (!now.isBefore(start)) {
                workedSecondsByAccount.merge(
                        entry.getKey(),
                        Duration.between(start, now).getSeconds(),
                        Long::sum);
            }
        }

        // Build currently on-duty list sorted by check-in time ascending
        List<Shift> activeInShifts = new ArrayList<>();
        for (Shift latest : latestByAccount.values()) {
            if (latest.getAction() == ShiftAction.IN) {
                activeInShifts.add(latest);
            }
        }
        activeInShifts.sort((a, b) -> {
            int cmp = a.getRecordedAt().compareTo(b.getRecordedAt());
            return cmp != 0 ? cmp : Long.compare(a.getId(), b.getId());
        });

        List<Map<String, Object>> onDutyList = new ArrayList<>();
        for (Shift latest : activeInShifts) {
            Account acc = accountById.get(latest.getAccountId());
            if (acc == null) continue;
            Account recorder = latest.getRecordedById() != null ? accountById.get(latest.getRecordedById()) : null;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("accountId", acc.getId());
            item.put("displayName", acc.getDisplayName());
            item.put("role", acc.getRole().name());
            item.put("checkedInAt", latest.getRecordedAt().toString());
            item.put("checkedInTime", formatGmt7Time(latest.getRecordedAt()));
            item.put("recordedById", latest.getRecordedById());
            item.put("recordedByName", recorder != null ? recorder.getDisplayName() : null);
            onDutyList.add(item);
        }

        // Build members summary (all accounts in the Studio for Admin-assisted controls & worked minutes)
        List<Map<String, Object>> membersList = new ArrayList<>();
        for (Account acc : studioAccounts) {
            Shift latest = latestByAccount.get(acc.getId());
            boolean onDuty = latest != null && latest.getAction() == ShiftAction.IN;
            long workedMins = workedSecondsByAccount.getOrDefault(acc.getId(), 0L) / 60L;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("accountId", acc.getId());
            m.put("displayName", acc.getDisplayName());
            m.put("role", acc.getRole().name());
            m.put("active", acc.isActive());
            m.put("onDuty", onDuty);
            m.put("checkedInAt", onDuty ? latest.getRecordedAt().toString() : null);
            m.put("checkedInTime", onDuty ? formatGmt7Time(latest.getRecordedAt()) : null);
            m.put("workedMinutesToday", workedMins);
            membersList.add(m);
        }

        // Build chronological shift log newest-first for UI clarity
        List<Map<String, Object>> eventsList = new ArrayList<>(dayShifts.size());
        for (Shift s : dayShifts) {
            eventsList.add(toEventView(s, accountById));
        }
        Collections.reverse(eventsList);

        Shift myLatest = latestByAccount.get(caller.accountId());
        boolean myOnDuty = myLatest != null && myLatest.getAction() == ShiftAction.IN;
        Map<String, Object> myStatus = new LinkedHashMap<>();
        myStatus.put("accountId", caller.accountId());
        myStatus.put("onDuty", myOnDuty);
        myStatus.put("checkedInAt", myOnDuty ? myLatest.getRecordedAt().toString() : null);
        myStatus.put("checkedInTime", myOnDuty ? formatGmt7Time(myLatest.getRecordedAt()) : null);
        myStatus.put("workedMinutesToday", workedSecondsByAccount.getOrDefault(caller.accountId(), 0L) / 60L);

        Map<String, Object> out = new LinkedHashMap<>();
        if (changed != null) {
            out.put("ok", true);
            out.put("changed", changed);
            if (createdEvent != null) {
                out.put("shift", toEventView(createdEvent, accountById));
            }
        }
        out.put("operatingDayId", day.getId());
        out.put("dayDate", day.getDayDate().toString());
        out.put("timezone", ClockConfig.STUDIO_ZONE.getId());
        out.put("serverNow", now.toString());
        out.put("revision", day.getRevision());
        out.put("onDutyCount", onDutyList.size());
        out.put("onDuty", onDutyList);
        out.put("members", membersList);
        out.put("events", eventsList);
        out.put("myStatus", myStatus);
        return out;
    }

    private static Map<String, Object> toEventView(Shift s, Map<Long, Account> accountById) {
        Account acc = s.getAccountId() != null ? accountById.get(s.getAccountId()) : null;
        String accountName = acc != null
                ? acc.getDisplayName()
                : (s.getStaffDisplayName() != null && !s.getStaffDisplayName().isBlank()
                        ? s.getStaffDisplayName()
                        : null);
        Account recorder = s.getRecordedById() != null ? accountById.get(s.getRecordedById()) : null;
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", s.getId());
        row.put("accountId", s.getAccountId());
        row.put("accountName", accountName);
        row.put("action", s.getAction().name());
        row.put("recordedById", s.getRecordedById());
        row.put("recordedByName", recorder != null ? recorder.getDisplayName() : null);
        row.put("recordedAt", s.getRecordedAt().toString());
        row.put("recordedTime", formatGmt7Time(s.getRecordedAt()));
        return row;
    }

    public static String formatGmt7Time(Instant instant) {
        return HHMM.format(instant.atZone(ClockConfig.STUDIO_ZONE));
    }
}
