package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.LoginThrottle;
import com.favorifoto.queue.service.StaffService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StaffController {
    private final StaffService staff;
    private final LoginThrottle throttle;

    public StaffController(StaffService staff, LoginThrottle throttle) {
        this.staff = staff;
        this.throttle = throttle;
    }

    @GetMapping("/api/staff/status")
    public Map<String, Object> status(HttpServletRequest req) {
        var session = staff.authenticate(Cookies.get(req, StaffService.COOKIE));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("authenticated", session.isPresent());
        out.put("name", session.map(StaffService.Session::name).orElse(null));
        return out;
    }

    @PostMapping("/api/staff/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody JsonNode body, HttpServletRequest req) {
        String name = body.path("name").isTextual() ? body.get("name").asText() : null;
        String password = body.path("password").isTextual() ? body.get("password").asText() : null;
        var result = throttle.guard("staff:" + req.getRemoteAddr(), () -> staff.login(name, password));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("name", result.name());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, Cookies.session(req, StaffService.COOKIE, result.token(), staff.ttl()))
                .body(out);
    }

    @PostMapping("/api/staff/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest req) {
        staff.logout(Cookies.get(req, StaffService.COOKIE));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, Cookies.clear(StaffService.COOKIE))
                .body(Map.of("ok", true));
    }
}
