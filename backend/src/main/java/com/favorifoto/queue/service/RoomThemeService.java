package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.RoomTheme;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.RoomThemeRepository;
import com.favorifoto.queue.storage.ThemeImageStorage;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Themes inside a Room and their preview images. Room.backdropTheme is kept as a text summary of the
 * Theme names, so reports and the board keep showing it without knowing about Themes.
 */
@Service
public class RoomThemeService {
    private static final Logger log = LoggerFactory.getLogger(RoomThemeService.class);
    private static final int MAX_THEMES_PER_ROOM = 30;
    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;

    private record ImageType(String contentType, String extension) {}

    private final RoomThemeRepository themes;
    private final RoomRepository rooms;
    private final OperatingDayService operatingDays;
    private final ThemeImageStorage storage;
    private final Clock clock;

    public RoomThemeService(RoomThemeRepository themes, RoomRepository rooms, OperatingDayService operatingDays,
                            ThemeImageStorage storage, Clock clock) {
        this.themes = themes;
        this.rooms = rooms;
        this.operatingDays = operatingDays;
        this.storage = storage;
        this.clock = clock;
    }

    /** Theme views grouped by Room id, in display order. */
    @Transactional(readOnly = true)
    public Map<Long, List<Map<String, Object>>> viewsByRoom(long studioId) {
        Map<Long, List<Map<String, Object>>> out = new HashMap<>();
        for (RoomTheme t : themes.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId)) {
            out.computeIfAbsent(t.getRoomId(), k -> new ArrayList<>()).add(toView(t));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> viewsForRoom(long studioId, long roomId) {
        return themes.findByStudioIdAndRoomIdOrderByDisplayOrderAscIdAsc(studioId, roomId).stream()
                .map(this::toView).toList();
    }

    @Transactional
    public Map<String, Object> create(long studioId, long roomId, String nameRaw) {
        Room room = findRoom(studioId, roomId);
        List<RoomTheme> existing = themes.findByStudioIdAndRoomIdOrderByDisplayOrderAscIdAsc(studioId, roomId);
        if (existing.size() >= MAX_THEMES_PER_ROOM) {
            throw new ApiException(HttpStatus.CONFLICT, "THEME_LIMIT_REACHED",
                    Map.of("max", MAX_THEMES_PER_ROOM), "Phòng đã đạt số chủ đề tối đa");
        }
        RoomTheme theme = new RoomTheme();
        theme.setStudioId(studioId);
        theme.setRoomId(roomId);
        theme.setName(validateName(nameRaw));
        theme.setDisplayOrder(existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getDisplayOrder() + 1);
        theme.setCreatedAt(Instant.now(clock));
        theme = themes.saveAndFlush(theme);
        syncRoomSummary(room);
        return toView(theme);
    }

    @Transactional
    public Map<String, Object> rename(long studioId, long themeId, String nameRaw) {
        RoomTheme theme = findTheme(studioId, themeId);
        theme.setName(validateName(nameRaw));
        themes.saveAndFlush(theme);
        syncRoomSummary(findRoom(studioId, theme.getRoomId()));
        return toView(theme);
    }

    /** Backs the legacy single backdropTheme text field: names the first Theme, creating it if needed. */
    @Transactional
    public void setPrimaryName(long studioId, long roomId, String name) {
        if (name.isBlank()) return;
        String clipped = name.length() > 120 ? name.substring(0, 120) : name;
        List<RoomTheme> existing = themes.findByStudioIdAndRoomIdOrderByDisplayOrderAscIdAsc(studioId, roomId);
        if (existing.isEmpty()) create(studioId, roomId, clipped);
        else rename(studioId, existing.get(0).getId(), clipped);
    }

    @Transactional
    public void delete(long studioId, long themeId) {
        RoomTheme theme = findTheme(studioId, themeId);
        themes.delete(theme);
        themes.flush();
        syncRoomSummary(findRoom(studioId, theme.getRoomId()));
        deleteImageAfterCommit(theme.getPreviewImageKey());
    }

    /** Each upload gets a new key, so browsers and the CDN can cache previews forever. */
    @Transactional
    public Map<String, Object> setPreviewImage(long studioId, long themeId, byte[] data) {
        RoomTheme theme = findTheme(studioId, themeId);
        if (data.length > MAX_IMAGE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_TOO_LARGE", Map.of("maxMb", 5),
                    "Ảnh vượt quá 5 MB");
        }
        ImageType type = sniff(data);
        String key = "themes/%d/%d-%s.%s".formatted(
                studioId, themeId, PublicTokens.readable(10).toLowerCase(), type.extension());
        try {
            storage.put(key, data, type.contentType());
        } catch (RuntimeException e) {
            log.error("Uploading theme preview {} failed", key, e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "IMAGE_UPLOAD_FAILED",
                    "Không tải được ảnh lên. Vui lòng thử lại");
        }
        String previousKey = theme.getPreviewImageKey();
        theme.setPreviewImageKey(key);
        themes.saveAndFlush(theme);
        operatingDays.bumpTodayRevisionIfPresent(studioId);
        deleteImageAfterCommit(previousKey);
        return toView(theme);
    }

    /** Image keys to clean up before the rows disappear with their Room or Studio. */
    List<String> imageKeys(long studioId, Long roomId) {
        return themes.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId).stream()
                .filter(t -> roomId == null || t.getRoomId().equals(roomId))
                .map(RoomTheme::getPreviewImageKey)
                .filter(k -> k != null)
                .toList();
    }

    void deleteImageAfterCommit(String key) {
        if (key == null) return;
        // Only after commit, so a rolled-back change never leaves a Theme pointing at a missing image.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    storage.delete(key);
                } catch (RuntimeException e) {
                    log.warn("Could not delete theme preview {}", key, e);
                }
            }
        });
    }

    /** Resolves an optional Theme choice for a Session, insisting it belongs to that Room. */
    RoomTheme requireInRoom(long studioId, long roomId, long themeId) {
        return themes.findByIdAndStudioId(themeId, studioId)
                .filter(t -> t.getRoomId() == roomId)
                .orElseThrow(RoomThemeService::notFound);
    }

    String previewUrl(long studioId, long themeId) {
        return themes.findByIdAndStudioId(themeId, studioId).map(this::previewUrl).orElse(null);
    }

    private String previewUrl(RoomTheme theme) {
        return theme.getPreviewImageKey() == null ? null : storage.publicUrl(theme.getPreviewImageKey());
    }

    private void syncRoomSummary(Room room) {
        String summary = themes.findByStudioIdAndRoomIdOrderByDisplayOrderAscIdAsc(room.getStudioId(), room.getId())
                .stream().map(RoomTheme::getName).collect(Collectors.joining(", "));
        room.setBackdropTheme(summary.length() > 200 ? summary.substring(0, 200) : summary);
        rooms.saveAndFlush(room);
        operatingDays.bumpTodayRevisionIfPresent(room.getStudioId());
    }

    private Room findRoom(long studioId, long roomId) {
        return rooms.findByIdAndStudioId(roomId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND",
                        "Không tìm thấy Phòng trong Studio này"));
    }

    private RoomTheme findTheme(long studioId, long themeId) {
        return themes.findByIdAndStudioId(themeId, studioId).orElseThrow(RoomThemeService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "THEME_NOT_FOUND", "Không tìm thấy chủ đề trong Phòng này");
    }

    private static String validateName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "THEME_NAME_REQUIRED", "Vui lòng nhập tên chủ đề hợp lệ");
        }
        return name;
    }

    /** Trusts the file's leading bytes, never the client's file name or content type. */
    private static ImageType sniff(byte[] d) {
        if (d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) {
            return new ImageType("image/jpeg", "jpg");
        }
        if (d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') {
            return new ImageType("image/png", "png");
        }
        if (d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') {
            return new ImageType("image/webp", "webp");
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_TYPE_UNSUPPORTED", "Chỉ nhận ảnh JPEG, PNG hoặc WebP");
    }

    private Map<String, Object> toView(RoomTheme t) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", t.getId());
        out.put("roomId", t.getRoomId());
        out.put("name", t.getName());
        out.put("previewUrl", previewUrl(t));
        out.put("displayOrder", t.getDisplayOrder());
        return out;
    }
}
