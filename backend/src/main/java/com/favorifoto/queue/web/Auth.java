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

    public AuthPrincipal requireAnyAuthenticated(HttpServletRequest req) {
        return resolve(req).orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Vui lòng đăng nhập để tiếp tục"));
    }

    /** Requires a Studio-scoped account (OWNER_ADMIN, CO_ADMIN, or STAFF). Rejects PLATFORM_ADMIN with 403. */
    public AuthPrincipal requireAuthenticated(HttpServletRequest req) {
        AuthPrincipal p = requireAnyAuthenticated(req);
        if (p.isPlatformAdmin() || p.studioIdOrNull() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Tài khoản Quản trị nền tảng không có quyền truy cập dữ liệu nội bộ Studio");
        }
        return p;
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

    public AuthPrincipal requirePlatformAdmin(HttpServletRequest req) {
        AuthPrincipal p = requireAnyAuthenticated(req);
        if (!p.isPlatformAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Chỉ Quản trị nền tảng mới có quyền thực hiện thao tác này");
        }
        return p;
    }
}
