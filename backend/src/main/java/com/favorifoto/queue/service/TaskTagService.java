package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.entity.TaskTag;
import com.favorifoto.queue.repo.StudioRepository;
import com.favorifoto.queue.repo.StudioTaskRepository;
import com.favorifoto.queue.repo.TaskTagRepository;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages Studio-scoped colored Task Tags. Seeds a default colored "Cleaning" tag once per Studio
 * (never recreated if an Admin removes it).
 */
@Service
public class TaskTagService {
    public static final String DEFAULT_CLEANING_TAG_NAME = "Cleaning";
    public static final String DEFAULT_CLEANING_TAG_COLOR = "#2f6b47";
    public static final int MAX_TAG_NAME_LENGTH = 60;
    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private final TaskTagRepository tags;
    private final StudioTaskRepository tasks;
    private final StudioRepository studios;
    private final OperatingDayService operatingDays;
    private final Clock clock;

    public TaskTagService(
            TaskTagRepository tags,
            StudioTaskRepository tasks,
            StudioRepository studios,
            OperatingDayService operatingDays,
            Clock clock) {
        this.tags = tags;
        this.tasks = tasks;
        this.studios = studios;
        this.operatingDays = operatingDays;
        this.clock = clock;
    }

    /** Seeds the default colored "Cleaning" tag once for a Studio if not yet seeded. */
    @Transactional
    public void ensureDefaultTagsSeeded(long studioId) {
        Studio studio = studios.findById(studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));
        if (studio.isDefaultTagsSeeded()) {
            return;
        }
        Studio locked = studios.lockById(studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));
        if (locked.isDefaultTagsSeeded()) {
            return;
        }
        if (!tags.existsByStudioIdAndNameIgnoreCase(studioId, DEFAULT_CLEANING_TAG_NAME)) {
            TaskTag cleaning = new TaskTag();
            cleaning.setStudioId(studioId);
            cleaning.setName(DEFAULT_CLEANING_TAG_NAME);
            cleaning.setColor(DEFAULT_CLEANING_TAG_COLOR);
            cleaning.setCreatedAt(Instant.now(clock));
            tags.saveAndFlush(cleaning);
        }
        locked.setDefaultTagsSeeded(true);
        studios.saveAndFlush(locked);
    }

    @Transactional
    public Map<String, Object> list(AuthPrincipal caller) {
        ensureDefaultTagsSeeded(caller.studioId());
        List<Map<String, Object>> out = new ArrayList<>();
        for (TaskTag tag : tags.findByStudioIdOrderByIdAsc(caller.studioId())) {
            out.add(toView(tag));
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("tags", out);
        return resp;
    }

    @Transactional
    public Map<String, Object> create(AuthPrincipal caller, String nameRaw, String colorRaw) {
        ensureDefaultTagsSeeded(caller.studioId());
        String name = validateName(nameRaw);
        String color = validateColor(colorRaw);

        if (tags.existsByStudioIdAndNameIgnoreCase(caller.studioId(), name)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "TAG_NAME_TAKEN",
                    "Nhãn công việc này đã tồn tại trong Studio");
        }

        TaskTag tag = new TaskTag();
        tag.setStudioId(caller.studioId());
        tag.setName(name);
        tag.setColor(color);
        tag.setCreatedAt(Instant.now(clock));
        try {
            tag = tags.saveAndFlush(tag);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "TAG_NAME_TAKEN",
                    "Nhãn công việc này đã tồn tại trong Studio");
        }

        operatingDays.bumpTodayRevisionIfPresent(caller.studioId());
        return toView(tag);
    }

    @Transactional
    public Map<String, Object> update(AuthPrincipal caller, long tagId, String nameRaw, String colorRaw) {
        ensureDefaultTagsSeeded(caller.studioId());
        TaskTag tag = tags.findByIdAndStudioId(tagId, caller.studioId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "TAG_NOT_FOUND", "Không tìm thấy nhãn công việc"));

        if (nameRaw != null) {
            String name = validateName(nameRaw);
            if (tags.existsByStudioIdAndNameIgnoreCaseAndIdNot(caller.studioId(), name, tagId)) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "TAG_NAME_TAKEN",
                        "Nhãn công việc này đã tồn tại trong Studio");
            }
            tag.setName(name);
        }
        if (colorRaw != null) {
            tag.setColor(validateColor(colorRaw));
        }

        try {
            tag = tags.saveAndFlush(tag);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "TAG_NAME_TAKEN",
                    "Nhãn công việc này đã tồn tại trong Studio");
        }

        operatingDays.bumpTodayRevisionIfPresent(caller.studioId());
        return toView(tag);
    }

    @Transactional
    public Map<String, Object> delete(AuthPrincipal caller, long tagId) {
        ensureDefaultTagsSeeded(caller.studioId());
        TaskTag tag = tags.findByIdAndStudioId(tagId, caller.studioId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "TAG_NOT_FOUND", "Không tìm thấy nhãn công việc"));

        tasks.clearTagForStudio(caller.studioId(), tagId);
        tags.delete(tag);
        tags.flush();

        operatingDays.bumpTodayRevisionIfPresent(caller.studioId());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        return out;
    }

    public static Map<String, Object> toView(TaskTag tag) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", tag.getId());
        m.put("name", tag.getName());
        m.put("color", tag.getColor());
        m.put("createdAt", tag.getCreatedAt() != null ? tag.getCreatedAt().toString() : null);
        return m;
    }

    private static String validateName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > MAX_TAG_NAME_LENGTH) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "TAG_NAME_REQUIRED",
                    "Vui lòng nhập tên nhãn công việc hợp lệ");
        }
        return name;
    }

    private static String validateColor(String raw) {
        String color = raw == null ? "" : raw.trim();
        if (color.isEmpty()) {
            return DEFAULT_CLEANING_TAG_COLOR;
        }
        if (!HEX_COLOR.matcher(color).matches()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_TAG_COLOR",
                    "Mã màu nhãn không hợp lệ (ví dụ: #2f6b47)");
        }
        return color.toLowerCase(Locale.ROOT);
    }
}
