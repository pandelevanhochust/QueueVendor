package com.favorifoto.queue.web;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import org.springframework.http.ResponseCookie;

final class Cookies {
    private Cookies() {}

    static String get(HttpServletRequest req, String name) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) if (c.getName().equals(name)) return c.getValue();
        return null;
    }

    static boolean https(HttpServletRequest req) {
        String proto = req.getHeader("X-Forwarded-Proto");
        return req.isSecure() || (proto != null && proto.split(",")[0].trim().equalsIgnoreCase("https"));
    }

    static String session(HttpServletRequest req, String name, String token, Duration ttl) {
        return ResponseCookie.from(name, token).httpOnly(true).sameSite("Lax").path("/")
                .secure(https(req)).maxAge(ttl).build().toString();
    }

    static String clear(String name) {
        return ResponseCookie.from(name, "").httpOnly(true).sameSite("Lax").path("/").maxAge(Duration.ZERO)
                .build().toString();
    }
}
