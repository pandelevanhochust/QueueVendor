package com.favorifoto.queue.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.favorifoto.queue.entity.AppState;
import com.favorifoto.queue.entity.Attendance;
import com.favorifoto.queue.repo.AppStateRepository;
import com.favorifoto.queue.repo.AttendanceRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StateService {
    private final AppStateRepository states;
    private final AttendanceRepository attendance;
    private final ObjectMapper mapper;

    public StateService(AppStateRepository states, AttendanceRepository attendance, ObjectMapper mapper) {
        this.states = states;
        this.attendance = attendance;
        this.mapper = mapper;
    }

    // ---- JSON helpers -------------------------------------------------------------------------

    public JsonNode parse(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonNode n = mapper.readTree(json);
            return n == null || n.isNull() ? null : n;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt stored JSON", e);
        }
    }

    private String write(JsonNode node) {
        if (node == null || node.isNull()) return null;
        try {
            return mapper.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- /api/state -----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> read() {
        return view(states.findById(AppState.ID).orElseThrow());
    }

    /** Cheap poll: full board only if it changed since `since`, otherwise just the revision. */
    @Transactional(readOnly = true)
    public Map<String, Object> readIfChanged(long since) {
        AppState s = states.findById(AppState.ID).orElseThrow();
        if (s.getRevision() == since) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("unchanged", true);
            out.put("revision", s.getRevision());
            return out;
        }
        return view(s);
    }

    @Transactional(readOnly = true)
    public long revision() {
        return states.findById(AppState.ID).orElseThrow().getRevision();
    }

    Map<String, Object> view(AppState s) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("options", parse(s.getOptionsJson()));
        out.put("nextGuest", s.getNextGuest());
        out.put("checkedIn", parse(s.getCheckedInJson()));
        out.put("activeGuest", parse(s.getActiveGuestJson()));
        out.put("revision", s.getRevision());
        return out;
    }

    /** Returns the current options array (or null if never saved). */
    @Transactional(readOnly = true)
    public JsonNode currentOptions() {
        return parse(states.findById(AppState.ID).orElseThrow().getOptionsJson());
    }

    /**
     * Replaces the whole board. If the caller sends "baseRevision" it must match the stored revision,
     * otherwise someone else changed the board in between and the write is refused (409).
     * @return the new revision
     */
    @Transactional
    public long save(JsonNode incoming, boolean manager) {
        if (incoming == null || !incoming.isObject() || !incoming.path("options").isArray()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Trạng thái không hợp lệ");
        }
        AppState s = states.lockState().orElseThrow();
        if (incoming.hasNonNull("baseRevision") && incoming.get("baseRevision").asLong(-1) != s.getRevision()) {
            throw new ApiException(HttpStatus.CONFLICT, "Lịch vừa được thay đổi trên thiết bị khác");
        }
        if (!manager && !StateValidator.isValid(parse(s.getOptionsJson()), incoming)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Nhân viên không thể ghi đè lịch hoặc thay đổi cấu hình phòng");
        }
        s.setOptionsJson(write(incoming.get("options")));
        if (incoming.has("nextGuest") && incoming.get("nextGuest").canConvertToInt()) {
            s.setNextGuest(incoming.get("nextGuest").asInt());
        }
        if (incoming.has("checkedIn")) s.setCheckedInJson(write(incoming.get("checkedIn")));
        if (incoming.has("activeGuest")) s.setActiveGuestJson(write(incoming.get("activeGuest")));
        s.bump();
        return s.getRevision();
    }

    // ---- manager: rooms ---------------------------------------------------------------------------

    @Transactional
    public JsonNode saveRooms(JsonNode incoming) {
        JsonNode list = incoming == null ? null : incoming.get("options");
        if (list == null || !list.isArray() || list.isEmpty() || list.size() > 16) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Cấu hình phòng không hợp lệ");
        }
        AppState s = states.lockState().orElseThrow();
        JsonNode parsed = parse(s.getOptionsJson());
        ArrayNode old = parsed != null && parsed.isArray() ? (ArrayNode) parsed : mapper.createArrayNode();

        ArrayNode result = mapper.createArrayNode();
        Set<Integer> kept = new HashSet<>();
        List<String> configs = new ArrayList<>();
        for (JsonNode item : list) {
            String room = item.path("room").isTextual() ? item.get("room").asText().trim() : "";
            String label = item.path("label").isTextual() ? item.get("label").asText().trim() : "";
            if (room.isEmpty() || label.isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Tên phòng và lựa chọn không được để trống");
            }
            JsonNode src = item.get("sourceIndex");
            JsonNode previous = null;
            if (src != null && src.isInt() && src.asInt() >= 0 && src.asInt() < old.size()) {
                previous = old.get(src.asInt());
                kept.add(src.asInt());
            }
            ObjectNode o = mapper.createObjectNode();
            o.put("room", room);
            o.put("label", label);
            o.set("slots", previous != null && previous.path("slots").isObject()
                    ? previous.get("slots") : mapper.createObjectNode());
            result.add(o);
            configs.add(room.toLowerCase() + "\u0000" + label.toLowerCase());
        }
        for (int i = 0; i < old.size(); i++) {
            if (!kept.contains(i) && old.get(i).path("slots").size() > 0) {
                throw new ApiException(HttpStatus.CONFLICT, "Không thể xóa lựa chọn đang có lượt đã đặt");
            }
        }
        if (new HashSet<>(configs).size() != configs.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Tên lựa chọn bị trùng");
        }
        s.setOptionsJson(write(result));
        s.bump();
        return result;
    }

    // ---- attendance ---------------------------------------------------------------------------------

    /** Logs the clock-in/out and updates the on-shift list in the same transaction; returns the new board. */
    @Transactional
    public Map<String, Object> addAttendance(JsonNode body, String forcedName) {
        String name = forcedName != null ? forcedName
                : body.path("name").isTextual() ? body.get("name").asText().trim() : "";
        String action = body.path("action").asText("");
        if (name.isEmpty() || name.length() > 100 || !(action.equals("in") || action.equals("out"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Thông tin chấm công không hợp lệ");
        }
        Attendance a = new Attendance();
        a.setName(name);
        a.setAction(action);
        String at = body.path("at").asText("");
        a.setAtText(at.length() > 100 ? at.substring(0, 100) : at);
        attendance.save(a);

        AppState s = states.lockState().orElseThrow();
        JsonNode current = parse(s.getCheckedInJson());
        ArrayNode list = mapper.createArrayNode();
        boolean present = false;
        if (current != null && current.isArray()) {
            for (JsonNode n : current) {
                if (n.asText().equals(name)) {
                    present = true;
                    if (action.equals("out")) continue;
                }
                list.add(n);
            }
        }
        if (action.equals("in") && !present) list.add(name);
        s.setCheckedInJson(write(list));
        s.bump();
        return view(s);
    }

    /** Oldest-first, last 1000 entries. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> attendanceLog() {
        List<Attendance> rows = new ArrayList<>(attendance.findTop1000ByOrderByIdDesc());
        java.util.Collections.reverse(rows);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Attendance a : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", a.getName());
            m.put("action", a.getAction());
            m.put("at", a.getAtText());
            out.add(m);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public JsonNode checkedIn() {
        return parse(states.findById(AppState.ID).orElseThrow().getCheckedInJson());
    }
}
