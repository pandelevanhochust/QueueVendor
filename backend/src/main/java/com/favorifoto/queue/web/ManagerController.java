package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.GuestService;
import com.favorifoto.queue.service.LoginThrottle;
import com.favorifoto.queue.service.ManagerService;
import com.favorifoto.queue.service.StaffService;
import com.favorifoto.queue.service.StateService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ManagerController {
    private final ManagerService managers;
    private final StaffService staff;
    private final StateService state;
    private final GuestService guests;
    private final Auth auth;
    private final LoginThrottle throttle;

    public ManagerController(ManagerService managers, StaffService staff, StateService state, GuestService guests,
                             Auth auth, LoginThrottle throttle) {
        this.managers = managers;
        this.staff = staff;
        this.state = state;
        this.guests = guests;
        this.auth = auth;
        this.throttle = throttle;
    }

    private ResponseEntity<Map<String, Object>> withSession(String token, HttpServletRequest req) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, Cookies.session(req, ManagerService.COOKIE, token, managers.ttl()))
                .body(Map.of("ok", true, "role", "manager"));
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }

    @GetMapping("/api/manager/status")
    public Map<String, Object> status(HttpServletRequest req) {
        return Map.of("configured", managers.configured(),
                "authenticated", managers.isAuthenticated(Cookies.get(req, ManagerService.COOKIE)));
    }

    @PostMapping("/api/manager/setup")
    public ResponseEntity<Map<String, Object>> setup(@RequestBody JsonNode body, HttpServletRequest req) {
        return withSession(managers.setup(text(body, "password")), req);
    }

    @PostMapping("/api/manager/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody JsonNode body, HttpServletRequest req) {
        String token = throttle.guard("manager:" + req.getRemoteAddr(), () -> managers.login(text(body, "password")));
        return withSession(token, req);
    }

    @PostMapping("/api/manager/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest req) {
        managers.logout(Cookies.get(req, ManagerService.COOKIE));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, Cookies.clear(ManagerService.COOKIE))
                .body(Map.of("ok", true));
    }

    @PostMapping("/api/manager/rooms")
    public Map<String, Object> rooms(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireManager(req);
        JsonNode options = state.saveRooms(body);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("options", options);
        out.put("revision", state.revision());
        return out;
    }

    @GetMapping("/api/manager/storage")
    public Map<String, Object> storage(HttpServletRequest req) {
        auth.requireManager(req);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customers", guests.customers());
        out.put("attendance", state.attendanceLog());
        out.put("checkedIn", state.checkedIn());
        return out;
    }

    // ---- staff accounts -------------------------------------------------------------------------

    @GetMapping("/api/manager/staff")
    public Map<String, Object> listStaff(HttpServletRequest req) {
        auth.requireManager(req);
        return Map.of("staff", staff.list());
    }

    @PostMapping("/api/manager/staff")
    public ResponseEntity<Map<String, Object>> createStaff(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireManager(req);
        return ResponseEntity.status(HttpStatus.CREATED).body(staff.create(text(body, "name"), text(body, "password")));
    }

    @PostMapping("/api/manager/staff/{id}/password")
    public Map<String, Object> resetStaffPassword(@PathVariable long id, @RequestBody JsonNode body,
                                                  HttpServletRequest req) {
        auth.requireManager(req);
        staff.resetPassword(id, text(body, "password"));
        return Map.of("ok", true);
    }

    @DeleteMapping("/api/manager/staff/{id}")
    public Map<String, Object> deleteStaff(@PathVariable long id, HttpServletRequest req) {
        auth.requireManager(req);
        staff.delete(id);
        return Map.of("ok", true);
    }
}
