package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.repo.RoomRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages flat Studio Rooms (name, description, Themes, flexible or fixed duration, active, displayOrder).
 * All operations are strictly scoped to the caller's studioId.
 */
@Service
public class RoomService {
    public static final int MIN_CHANGEOVER_MINUTES = 0;
    public static final int MAX_CHANGEOVER_MINUTES = 30;
    public static final int MIN_MAX_FIXED_PER_HOUR = 0;
    public static final int MAX_MAX_FIXED_PER_HOUR = 12;

    private final RoomRepository rooms;
    private final OperatingDayService operatingDays;
    private final RoomSessionGuard sessionGuard;
    private final RoomThemeService themes;
    private final Clock clock;

    public RoomService(RoomRepository rooms, OperatingDayService operatingDays,
                       RoomSessionGuard sessionGuard, RoomThemeService themes, Clock clock) {
        this.rooms = rooms;
        this.operatingDays = operatingDays;
        this.sessionGuard = sessionGuard;
        this.themes = themes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(long studioId, boolean activeOnly) {
        List<Room> rows = activeOnly
                ? rooms.findByStudioIdAndActiveOrderByDisplayOrderAscIdAsc(studioId, true)
                : rooms.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
        Map<Long, List<Map<String, Object>>> themesByRoom = themes.viewsByRoom(studioId);
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Room r : rows) out.add(toView(r, themesByRoom.getOrDefault(r.getId(), List.of())));
        return out;
    }

    @Transactional
    public Map<String, Object> create(long studioId, String nameRaw, String descriptionRaw,
                                      String backdropThemeRaw, Boolean fixedDuration, Integer durationMinutes,
                                      Integer displayOrder) {
        return create(studioId, nameRaw, descriptionRaw, backdropThemeRaw, fixedDuration, durationMinutes,
                displayOrder, null, null);
    }

    @Transactional
    public Map<String, Object> create(long studioId, String nameRaw, String descriptionRaw,
                                      String backdropThemeRaw, Boolean fixedDuration, Integer durationMinutes,
                                      Integer displayOrder, Integer changeoverMinutes, Integer maxFixedPerHour) {
        String name = validateName(nameRaw);
        String description = sanitizeText(descriptionRaw, 500);
        String backdropTheme = sanitizeText(backdropThemeRaw, 200);

        int nextOrder;
        if (displayOrder != null) {
            nextOrder = Math.max(0, displayOrder);
        } else {
            List<Room> existing = rooms.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
            nextOrder = existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getDisplayOrder() + 1;
        }

        Room room = new Room();
        room.setStudioId(studioId);
        room.setName(name);
        room.setDescription(description);
        room.setBackdropTheme("");
        room.setFixedDuration(false);
        room.setDefaultDurationMinutes(SessionDurationPolicy.MAX_SHOOT_MINUTES);
        applyDuration(room, fixedDuration, durationMinutes);
        if (changeoverMinutes != null) room.setChangeoverMinutes(validateChangeover(changeoverMinutes));
        if (maxFixedPerHour != null) room.setMaxFixedPerHour(validateMaxFixedPerHour(maxFixedPerHour));
        room.setActive(true);
        room.setDisplayOrder(nextOrder);
        room.setCreatedAt(Instant.now(clock));
        Room saved = rooms.saveAndFlush(room);
        themes.setPrimaryName(studioId, saved.getId(), backdropTheme);
        operatingDays.bumpTodayRevisionIfPresent(studioId);
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> update(long studioId, long roomId, String nameRaw, String descriptionRaw,
                                      String backdropThemeRaw, Boolean fixedDuration, Integer durationMinutes,
                                      Integer displayOrder) {
        return update(studioId, roomId, nameRaw, descriptionRaw, backdropThemeRaw, fixedDuration, durationMinutes,
                displayOrder, null, null);
    }

    @Transactional
    public Map<String, Object> update(long studioId, long roomId, String nameRaw, String descriptionRaw,
                                      String backdropThemeRaw, Boolean fixedDuration, Integer durationMinutes,
                                      Integer displayOrder, Integer changeoverMinutes, Integer maxFixedPerHour) {
        Room room = findOwned(studioId, roomId);
        if (nameRaw != null) room.setName(validateName(nameRaw));
        if (descriptionRaw != null) room.setDescription(sanitizeText(descriptionRaw, 500));
        applyDuration(room, fixedDuration, durationMinutes);
        if (displayOrder != null) room.setDisplayOrder(Math.max(0, displayOrder));
        if (changeoverMinutes != null) room.setChangeoverMinutes(validateChangeover(changeoverMinutes));
        if (maxFixedPerHour != null) room.setMaxFixedPerHour(validateMaxFixedPerHour(maxFixedPerHour));
        Room saved = rooms.saveAndFlush(room);
        String backdropTheme = backdropThemeRaw == null ? null : sanitizeText(backdropThemeRaw, 200);
        if (backdropTheme != null && !backdropTheme.equals(room.getBackdropTheme())) {
            themes.setPrimaryName(studioId, roomId, backdropTheme);
        }
        operatingDays.bumpTodayRevisionIfPresent(studioId);
        return toView(saved);
    }

    @Transactional
    public List<Map<String, Object>> reorder(long studioId, List<Long> orderedRoomIds) {
        if (orderedRoomIds == null || orderedRoomIds.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Danh sách phòng không hợp lệ");
        }
        List<Room> existing = rooms.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
        Map<Long, Room> byId = new HashMap<>();
        for (Room r : existing) byId.put(r.getId(), r);

        int idx = 0;
        for (Long id : orderedRoomIds) {
            Room r = byId.remove(id);
            if (r == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND", "Không tìm thấy Phòng trong Studio này");
            }
            r.setDisplayOrder(idx++);
            rooms.save(r);
        }
        for (Room remaining : existing) {
            if (byId.containsKey(remaining.getId())) {
                remaining.setDisplayOrder(idx++);
                rooms.save(remaining);
            }
        }
        operatingDays.bumpTodayRevisionIfPresent(studioId);
        return list(studioId, false);
    }

    @Transactional
    public Map<String, Object> archive(long studioId, long roomId) {
        Room room = findOwned(studioId, roomId);
        // Lock today's OperatingDay before checking active Sessions to prevent concurrent booking TOCTOU races.
        operatingDays.lockTodayIfPresent(studioId);
        LocalDate today = operatingDays.todayDate();
        if (sessionGuard.hasActiveSessionsToday(studioId, roomId, today)) {
            throw new ApiException(HttpStatus.CONFLICT, "ROOM_HAS_ACTIVE_SESSIONS",
                    "Không thể lưu trữ Phòng vì đang có ca chụp hoạt động trong hôm nay");
        }
        room.setActive(false);
        Room saved = rooms.save(room);
        operatingDays.bumpTodayRevisionIfPresent(studioId);
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> restore(long studioId, long roomId) {
        Room room = findOwned(studioId, roomId);
        room.setActive(true);
        Room saved = rooms.save(room);
        operatingDays.bumpTodayRevisionIfPresent(studioId);
        return toView(saved);
    }

    @Transactional
    public void delete(long studioId, long roomId) {
        Room room = findOwned(studioId, roomId);
        // Lock today's OperatingDay before checking Session references to prevent concurrent booking TOCTOU races.
        operatingDays.lockTodayIfPresent(studioId);
        LocalDate today = operatingDays.todayDate();
        if (sessionGuard.hasHistoricalSessions(studioId, roomId)
                || sessionGuard.hasActiveSessionsToday(studioId, roomId, today)) {
            throw new ApiException(HttpStatus.CONFLICT, "ROOM_HAS_HISTORICAL_SESSIONS",
                    "Không thể xóa vĩnh viễn Phòng đã có lịch sử chụp; hãy chọn Lưu trữ");
        }
        themes.imageKeys(studioId, roomId).forEach(themes::deleteImageAfterCommit);
        rooms.delete(room);
        operatingDays.bumpTodayRevisionIfPresent(studioId);
    }

    private Room findOwned(long studioId, long roomId) {
        return rooms.findByIdAndStudioId(roomId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND",
                        "Không tìm thấy Phòng trong Studio này"));
    }

    private static String validateName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ROOM_NAME_REQUIRED",
                    "Vui lòng nhập tên Phòng hợp lệ");
        }
        return name;
    }

    private static String sanitizeText(String raw, int maxLen) {
        if (raw == null) return "";
        String s = raw.trim();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    /** Minutes without the flag mean a fixed duration, so older clients keep working. */
    private static void applyDuration(Room room, Boolean fixed, Integer minutes) {
        if (minutes != null && !Boolean.FALSE.equals(fixed)) {
            if (minutes < SessionDurationPolicy.MIN_SESSION_MINUTES || minutes > SessionDurationPolicy.MAX_ROOM_MINUTES) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION",
                        Map.of("min", SessionDurationPolicy.MIN_SESSION_MINUTES,
                                "max", SessionDurationPolicy.MAX_ROOM_MINUTES),
                        "Thời lượng cố định phải từ 5 đến 120 phút");
            }
            room.setDefaultDurationMinutes(minutes);
            room.setFixedDuration(true);
        } else if (fixed != null) {
            room.setFixedDuration(fixed);
        }
    }

    private static int validateChangeover(int minutes) {
        if (minutes < MIN_CHANGEOVER_MINUTES || minutes > MAX_CHANGEOVER_MINUTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CHANGEOVER",
                    Map.of("min", MIN_CHANGEOVER_MINUTES, "max", MAX_CHANGEOVER_MINUTES),
                    "Thời gian chuyển ca phải từ 0 đến 30 phút");
        }
        return minutes;
    }

    private static int validateMaxFixedPerHour(int cap) {
        if (cap < MIN_MAX_FIXED_PER_HOUR || cap > MAX_MAX_FIXED_PER_HOUR) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MAX_FIXED",
                    Map.of("min", MIN_MAX_FIXED_PER_HOUR, "max", MAX_MAX_FIXED_PER_HOUR),
                    "Số lượt cố định tối đa mỗi giờ phải từ 0 đến 12");
        }
        return cap;
    }

    private Map<String, Object> toView(Room r) {
        return toView(r, themes.viewsForRoom(r.getStudioId(), r.getId()));
    }

    static Map<String, Object> toView(Room r, List<Map<String, Object>> themeViews) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", r.getId());
        out.put("studioId", r.getStudioId());
        out.put("name", r.getName());
        out.put("description", r.getDescription());
        out.put("backdropTheme", r.getBackdropTheme());
        out.put("themes", themeViews);
        out.put("fixedDuration", r.isFixedDuration());
        out.put("defaultDurationMinutes", SessionDurationPolicy.single(r));
        out.put("sessionMinMinutes", SessionDurationPolicy.perShoot(r));
        out.put("changeoverMinutes", r.getChangeoverMinutes());
        out.put("maxFixedPerHour", r.getMaxFixedPerHour());
        out.put("active", r.isActive());
        out.put("displayOrder", r.getDisplayOrder());
        out.put("createdAt", r.getCreatedAt() != null ? r.getCreatedAt().toString() : null);
        return out;
    }
}
