package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.StudioRepository;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages Studio settings including 24-hour GMT+7 default Operating Hours. */
@Service
public class StudioSettingsService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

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

        studio.setDefaultOpenTime(nextOpen);
        studio.setDefaultCloseTime(nextClose);
        studios.save(studio);

        operatingDays.syncTodayHoursIfPresent(studioId, nextOpen, nextClose);
        return toView(studio);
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
        out.put("cleaningIntervalMinutes", studio.getCleaningIntervalMinutes());
        return out;
    }
}
