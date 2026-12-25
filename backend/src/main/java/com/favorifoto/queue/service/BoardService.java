package com.favorifoto.queue.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.favorifoto.queue.entity.AppState;
import com.favorifoto.queue.repo.AppStateRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Small, atomic board actions. Each one locks the board row, checks the rules against the *current* board,
 * applies one change and bumps the revision — so concurrent devices can never overwrite each other.
 */
@Service
public class BoardService {
    private static final int MAX_ROUNDS = 12;

    private final AppStateRepository states;
    private final StateService state;
    private final ObjectMapper mapper;
    private final Clock clock;

    public BoardService(AppStateRepository states, StateService state, ObjectMapper mapper, Clock clock) {
        this.states = states;
        this.state = state;
        this.mapper = mapper;
        this.clock = clock;
    }

    private record Board(AppState row, ArrayNode options) {}

    private Board lock() {
        AppState s = states.lockState().orElseThrow();
        JsonNode parsed = state.parse(s.getOptionsJson());
        if (parsed == null || !parsed.isArray()) {
            throw new ApiException(HttpStatus.CONFLICT, "Lịch chưa được khởi tạo. Hãy tải lại trang.");
        }
        return new Board(s, (ArrayNode) parsed);
    }

    private Map<String, Object> commit(Board b, Map<String, Object> extra) {
        try {
            b.row().setOptionsJson(mapper.writeValueAsString(b.options()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        b.row().bump();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.putAll(extra);
        out.put("state", state.view(b.row()));
        return out;
    }

    private static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message);
    }

    // ---- bookings -------------------------------------------------------------------------------------

    /** Reserves `rounds` consecutive 10-minute rounds for one guest and assigns ticket numbers. */
    @Transactional
    public Map<String, Object> book(String room, String label, String time, int rounds, String name) {
        if (room == null || label == null || time == null || rounds < 1 || rounds > MAX_ROUNDS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Thông tin đặt lượt không hợp lệ");
        }
        Board b = lock();
        int oi = BoardRules.optionIndex(b.options(), room, label);
        int start = BoardRules.TIMES.indexOf(time);
        if (oi < 0 || start < 0) throw new ApiException(HttpStatus.BAD_REQUEST, "Thông tin đặt lượt không hợp lệ");

        List<String> chosen = new ArrayList<>();
        for (int k = 0; k < rounds; k++) {
            int idx = start + k * 2;
            if (idx >= BoardRules.TIMES.size() || !BoardRules.roomStartAvailable(b.options(), room, BoardRules.TIMES.get(idx), -1)) {
                throw conflict("Khung giờ này vừa được đặt ở thiết bị khác. Vui lòng chọn giờ khác.");
            }
            chosen.add(BoardRules.TIMES.get(idx));
        }
        String guest = name == null || name.isBlank() ? "Khách" : name.trim();
        if (guest.length() > 100) guest = guest.substring(0, 100);
        int first = b.row().getNextGuest();
        ObjectNode slots = (ObjectNode) b.options().get(oi).get("slots");
        for (int k = 0; k < chosen.size(); k++) {
            ObjectNode r = mapper.createObjectNode();
            r.put("number", first + k);
            r.put("name", guest);
            r.put("status", "waiting");
            slots.set(chosen.get(k), r);
        }
        b.row().setNextGuest(first + chosen.size());
        return commit(b, Map.of("number", first, "count", chosen.size()));
    }

    // ---- round status -------------------------------------------------------------------------------

    @Transactional
    public Map<String, Object> start(int number) {
        Board b = lock();
        BoardRules.Loc loc = require(b, number);
        String status = loc.round().path("status").asText();
        if (!"waiting".equals(status)) throw conflict("Lượt này đã được xử lý ở thiết bị khác");
        if (!BoardRules.canStart(b.options(), loc)) throw conflict("Chưa đến lượt: phòng đang có lượt khác");
        loc.round().put("status", "on air");
        loc.round().put("startedAt", clock.millis());
        return commit(b, Map.of());
    }

    @Transactional
    public Map<String, Object> finish(int number) {
        Board b = lock();
        BoardRules.Loc loc = require(b, number);
        String status = loc.round().path("status").asText();
        if ("done".equals(status)) return commit(b, Map.of()); // already finished elsewhere: just resync
        if (!"on air".equals(status) && !"remind".equals(status)) throw conflict("Lượt này chưa bắt đầu");
        loc.round().put("status", "done");
        return commit(b, Map.of());
    }

    /** The 10 minutes ran out. Idempotent: only a running round flips to "remind". */
    @Transactional
    public Map<String, Object> expire(int number) {
        Board b = lock();
        BoardRules.Loc loc = require(b, number);
        if ("on air".equals(loc.round().path("status").asText())) loc.round().put("status", "remind");
        return commit(b, Map.of());
    }

    /**
     * Moves a waiting round to another start time. Staff: the slot must be free in the whole room.
     * Manager override: only the same option's row must be free (may overlap another option in the room).
     */
    @Transactional
    public Map<String, Object> move(int number, String newTime, boolean override) {
        Board b = lock();
        BoardRules.Loc loc = require(b, number);
        if (!"waiting".equals(loc.round().path("status").asText())) {
            throw conflict("Chỉ đổi giờ được lượt đang chờ");
        }
        JsonNode option = b.options().get(loc.optionIndex());
        ObjectNode slots = (ObjectNode) option.get("slots");
        boolean ok = newTime != null && BoardRules.TIMES.contains(newTime) && !newTime.equals(loc.time())
                && (override ? !slots.has(newTime)
                             : BoardRules.roomStartAvailable(b.options(), option.path("room").asText(), newTime, number));
        if (!ok) throw conflict("Khung giờ này không còn trống");
        slots.remove(loc.time());
        slots.set(newTime, loc.round());
        return commit(b, Map.of());
    }

    private BoardRules.Loc require(Board b, int number) {
        BoardRules.Loc loc = BoardRules.find(b.options(), number);
        if (loc == null) throw new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy lượt này");
        return loc;
    }
}
