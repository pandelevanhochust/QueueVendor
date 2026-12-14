package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.StateService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The staff board. Everything here needs a staff (or manager) login. */
@RestController
public class StateController {
    private final StateService state;
    private final Auth auth;

    public StateController(StateService state, Auth auth) {
        this.state = state;
        this.auth = auth;
    }

    /** With ?since=N, answers {unchanged:true} when the board is still at revision N (cheap polling). */
    @GetMapping("/api/state")
    public Map<String, Object> get(@RequestParam(required = false) Long since, HttpServletRequest req) {
        auth.requireStaff(req);
        return since == null ? state.read() : state.readIfChanged(since);
    }

    @PostMapping("/api/state")
    public Map<String, Object> save(@RequestBody JsonNode body, HttpServletRequest req) {
        long revision = state.save(body, auth.requireStaff(req).manager());
        return Map.of("ok", true, "revision", revision);
    }

    @PostMapping("/api/attendance")
    public Map<String, Object> attendance(@RequestBody JsonNode body, HttpServletRequest req) {
        Auth.Principal who = auth.requireStaff(req);
        // Staff are recorded under their own account name, never a name typed into the form.
        Map<String, Object> board = state.addAttendance(body, who.manager() ? null : who.name());
        return Map.of("ok", true, "state", board);
    }
}
