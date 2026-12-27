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
 * Manages flat Studio Rooms (name, description, backdropTheme, defaultDurationMinutes, active, displayOrder).
 * All operations are strictly scoped to the caller's studioId.
 */
@Service
public class RoomService {
    private static final int MIN_DURATION = 5;
    private static final int MAX_DURATION = 120;

    private final RoomRepository rooms;
    private final OperatingDayService operatingDays;
    private final RoomSessionGuard sessionGuard;
    private final Clock clock;

    public RoomService(RoomRepository rooms, OperatingDayService operatingDays,
                       RoomSessionGuard sessionGuard, Clock clock) {
        this.rooms = rooms;
        this.operatingDays = operatingDays;
        this.sessionGuard = sessionGuard;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(long studioId, boolean activeOnly) {
        List<Room> rows = activeOnly
                ? rooms.findByStudioIdAndActiveOrderByDisplayOrderAscIdAsc(studioId, true)
                : rooms.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Room r : rows) out.add(toView(r));
        return out;
    }

    @Transactional
    public Map<String, Object> create(long studioId, String nameRaw, String descriptionRaw,
                                      String backdropThemeRaw, Integer durationMinutes, Integer displayOrder) {
        String name = validateName(nameRaw);
        String description = sanitizeText(descriptionRaw, 500);
        String backdropTheme = sanitizeText(backdropThemeRaw, 200);
        int duration = durationMinutes == null ? 10 : validateDuration(durationMinutes);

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
        room.setBackdropTheme(backdropTheme);
        room.setDefaultDurationMinutes(duration);
        room.setActive(true);
        room.setDisplayOrder(nextOrder);
        room.setCreatedAt(Instant.now(clock));
        Room saved = rooms.saveAndFlush(room);
        operatingDays.bumpTodayRevisionIfPresent(studioId);
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> update(long studioId, long roomId, String nameRaw, String descriptionRaw,
                                      String backdropThemeRaw, Integer durationMinutes, Integer displayOrder) {
        Room room = findOwned(studioId, roomId);
        if (nameRaw != null) room.setName(validateName(nameRaw));
        if (descriptionRaw != null) room.setDescription(sanitizeText(descriptionRaw, 500));
        if (backdropThemeRaw != null) room.setBackdropTheme(sanitizeText(backdropThemeRaw, 200));
        if (durationMinutes != null) room.setDefaultDurationMinutes(validateDuration(durationMinutes));
        if (displayOrder != null) room.setDisplayOrder(Math.max(0, displayOrder));
        Room saved = rooms.save(room);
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

    private static int validateDuration(int minutes) {
        if (minutes < MIN_DURATION || minutes > MAX_DURATION || minutes % 5 != 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION",
                    Map.of("min", MIN_DURATION, "max", MAX_DURATION),
                    "Thời lượng mặc định phải là bội số của 5 phút (từ 5 đến 120 phút)");
        }
        return minutes;
    }

    public static Map<String, Object> toView(Room r) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", r.getId());
        out.put("studioId", r.getStudioId());
        out.put("name", r.getName());
        out.put("description", r.getDescription());
        out.put("backdropTheme", r.getBackdropTheme());
        out.put("defaultDurationMinutes", r.getDefaultDurationMinutes());
        out.put("active", r.isActive());
        out.put("displayOrder", r.getDisplayOrder());
        out.put("createdAt", r.getCreatedAt() != null ? r.getCreatedAt().toString() : null);
        return out;
    }
}
