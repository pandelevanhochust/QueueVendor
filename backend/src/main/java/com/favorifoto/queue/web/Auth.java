package com.favorifoto.queue.web;

import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.AuthService;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Resolves the caller from the unified HttpOnly favori_session cookie and enforces role checks.
 * Always derives studioId from the server-side auth_session row (never from client input).
 */
@Component
public class Auth {
    private final AuthService authService;

    public Auth(AuthService authService) {
        this.authService = authService;
    }

    public Optional<AuthPrincipal> resolve(HttpServletRequest req) {
        return authService.authenticate(Cookies.get(req, AuthService.COOKIE));
    }

    public AuthPrincipal requireAuthenticated(HttpServletRequest req) {
        return resolve(req).orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Vui lòng đăng nhập để tiếp tục"));
    }

    public AuthPrincipal requireAdmin(HttpServletRequest req) {
        AuthPrincipal p = requireAuthenticated(req);
        if (!p.isAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Bạn không có quyền thực hiện thao tác này");
        }
        return p;
    }

    public AuthPrincipal requireOwnerAdmin(HttpServletRequest req) {
        AuthPrincipal p = requireAuthenticated(req);
        if (!p.isOwnerAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Chỉ Chủ quản trị mới có quyền thực hiện thao tác này");
        }
        return p;
    }
}
