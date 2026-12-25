package com.favorifoto.queue.web;

import jakarta.servlet.http.HttpServletRequest;

/** Extracts the real client IP behind reverse proxies (Next.js / Docker / nginx). */
final class ClientIp {
    private ClientIp() {}

    static String resolve(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String first = xff.split(",")[0].trim();
            if (!first.isEmpty()) return first;
        }
        String realIp = req.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        String remote = req.getRemoteAddr();
        return remote == null ? "unknown" : remote;
    }
}
