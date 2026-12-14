package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.GuestService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GuestController {
    private final GuestService guests;
    private final Auth auth;
    private final String publicUrl;

    public GuestController(GuestService guests, Auth auth, @Value("${app.public-url:}") String publicUrl) {
        this.guests = guests;
        this.auth = auth;
        this.publicUrl = publicUrl == null ? "" : publicUrl.trim();
    }

    @PostMapping("/api/guest-link")
    public ResponseEntity<Map<String, Object>> createLink(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireStaff(req);
        String token = guests.createLink(body);
        String base = publicUrl;
        if (base.isEmpty()) {
            String proto = req.getHeader("X-Forwarded-Proto");
            String scheme = proto == null || proto.isBlank() ? "http" : proto.split(",")[0].trim();
            String host = req.getHeader("Host");
            base = scheme + "://" + (host == null || host.isBlank() ? "localhost:8000" : host);
        }
        base = base.replaceAll("/+$", "");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", token);
        out.put("url", base + "/guest?token=" + token);
        return ResponseEntity.status(HttpStatus.CREATED).body(out);
    }

    @GetMapping("/api/guest/{token}")
    public Map<String, Object> view(@PathVariable String token) {
        return guests.view(token);
    }

    @PostMapping("/api/guest/{token}/{action}")
    public Map<String, Object> update(@PathVariable String token, @PathVariable String action,
                                      @RequestBody JsonNode body) {
        guests.update(token, action, body);
        return Map.of("ok", true);
    }
}
