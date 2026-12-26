package com.favorifoto.queue.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.StudioRepository;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages Studio settings including 24-hour GMT+7 default Operating Hours and Cleaning Task configuration. */
@Service
public class StudioSettingsService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    public static final int MIN_CLEANING_INTERVAL = 15;
    public static final int MAX_CLEANING_INTERVAL = 720;
    public static final int MAX_CHECKLIST_ITEMS = 20;
    public static final int MAX_CHECKLIST_ITEM_LENGTH = 160;
    public static final List<String> DEFAULT_CLEANING_CHECKLIST = List.of(
            "Lau sàn khu vực chụp / Sweep studio floor",
            "Sắp xếp đạo cụ & phông nền / Tidy props & backdrops",
            "Lau kính, gương & kệ / Wipe mirrors & shelves");

    private static final ObjectMapper STATIC_OM = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    private final StudioRepository studios;
    private final OperatingDayService operatingDays;

    public StudioSettingsService(StudioRepository studios, OperatingDayService operatingDays) {
        this.studios = studios;
        this.operatingDays = operatingDays;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getSettings(long studioId) {
        Studio studio = studios.findById(studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));
        return toView(studio);
    }

    @Transactional
    public Map<String, Object> updateSettings(long studioId, String nameRaw, String openTimeRaw, String closeTimeRaw) {
        return updateSettings(studioId, nameRaw, openTimeRaw, closeTimeRaw, null, null, null);
    }

    @Transactional
    public Map<String, Object> updateSettings(
            long studioId,
            String nameRaw,
            String openTimeRaw,
            String closeTimeRaw,
            Integer cleaningIntervalMinutes,
            List<String> cleaningChecklistRaw) {
        return updateSettings(
                studioId, nameRaw, openTimeRaw, closeTimeRaw, null, cleaningIntervalMinutes, cleaningChecklistRaw);
    }

    @Transactional
    public Map<String, Object> updateSettings(
            long studioId,
            String nameRaw,
            String openTimeRaw,
            String closeTimeRaw,
            Boolean cleaningEnabled,
            Integer cleaningIntervalMinutes,
            List<String> cleaningChecklistRaw) {
        Studio studio = studios.findById(studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));

        if (nameRaw != null) {
            String trimmed = nameRaw.trim();
            if (trimmed.isEmpty() || trimmed.length() > 120) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "STUDIO_NAME_REQUIRED",
                        "Vui lòng nhập tên Studio hợp lệ");
            }
            studio.setName(trimmed);
        }

        LocalTime nextOpen = openTimeRaw != null ? parseTime(openTimeRaw) : studio.getDefaultOpenTime();
        LocalTime nextClose = closeTimeRaw != null ? parseTime(closeTimeRaw) : studio.getDefaultCloseTime();

        if (!nextOpen.isBefore(nextClose) || Duration.between(nextOpen, nextClose).toMinutes() < 10) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATING_HOURS",
                    "Giờ mở cửa phải trước giờ đóng cửa ít nhất 10 phút");
        }
        if (nextOpen.getMinute() % 5 != 0 || nextClose.getMinute() % 5 != 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATING_HOURS",
                    "Giờ hoạt động cần chọn theo bước 5 phút");
        }

        if (cleaningEnabled != null) {
            studio.setCleaningEnabled(cleaningEnabled);
        }

        if (cleaningIntervalMinutes != null) {
            if (cleaningIntervalMinutes < MIN_CLEANING_INTERVAL || cleaningIntervalMinutes > MAX_CLEANING_INTERVAL) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_CLEANING_INTERVAL",
                        Map.of("min", MIN_CLEANING_INTERVAL, "max", MAX_CLEANING_INTERVAL),
                        "Chu kỳ dọn dẹp cần từ 15 đến 720 phút");
            }
            studio.setCleaningIntervalMinutes(cleaningIntervalMinutes);
        }

        if (cleaningChecklistRaw != null) {
            List<String> sanitized = sanitizeChecklist(cleaningChecklistRaw);
            if (sanitized.isEmpty()) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "CLEANING_CHECKLIST_REQUIRED",
                        "Danh sách việc dọn dẹp cần có ít nhất 1 mục");
            }
            studio.setCleaningChecklistJson(serializeChecklist(sanitized));
        }

        studio.setDefaultOpenTime(nextOpen);
        studio.setDefaultCloseTime(nextClose);
        studios.save(studio);

        operatingDays.syncTodayHoursIfPresent(studioId, nextOpen, nextClose);
        return toView(studio);
    }

    public static List<String> sanitizeChecklist(List<String> raw) {
        if (raw == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String item : raw) {
            if (item == null) continue;
            String trimmed = item.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.length() > MAX_CHECKLIST_ITEM_LENGTH) {
                trimmed = trimmed.substring(0, MAX_CHECKLIST_ITEM_LENGTH);
            }
            out.add(trimmed);
            if (out.size() >= MAX_CHECKLIST_ITEMS) break;
        }
        return out;
    }

    public static List<String> parseChecklistOrDefault(String json) {
        List<String> parsed = parseChecklist(json);
        return parsed.isEmpty() ? DEFAULT_CLEANING_CHECKLIST : parsed;
    }

    public static List<String> parseChecklist(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> raw = STATIC_OM.readValue(json, STRING_LIST);
            return sanitizeChecklist(raw);
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public static String serializeChecklist(List<String> items) {
        try {
            return STATIC_OM.writeValueAsString(items);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize cleaning checklist", e);
        }
    }

    private static LocalTime parseTime(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (!s.matches("^([01]\\d|2[0-3]):[0-5]\\d$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATING_HOURS",
                    "Định dạng giờ không hợp lệ (HH:mm)");
        }
        try {
            return LocalTime.parse(s, HHMM);
        } catch (DateTimeParseException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATING_HOURS",
                    "Định dạng giờ không hợp lệ (HH:mm)");
        }
    }

    public static Map<String, Object> toView(Studio studio) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", studio.getId());
        out.put("name", studio.getName());
        out.put("defaultOpenTime", HHMM.format(studio.getDefaultOpenTime()));
        out.put("defaultCloseTime", HHMM.format(studio.getDefaultCloseTime()));
        out.put("cleaningEnabled", studio.isCleaningEnabled());
        out.put("cleaningIntervalMinutes", studio.getCleaningIntervalMinutes());
        out.put("cleaningChecklist", parseChecklistOrDefault(studio.getCleaningChecklistJson()));
        return out;
    }
}
