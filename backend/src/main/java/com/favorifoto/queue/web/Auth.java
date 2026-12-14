package com.favorifoto.queue.web;

import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.ManagerService;
import com.favorifoto.queue.service.StaffService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Resolves who is calling. Managers may do everything staff can. */
@Component
public class Auth {
    /** @param name display name for staff; null for managers */
    public record Principal(boolean manager, String name) {}

    private final ManagerService managers;
    private final StaffService staff;

    public Auth(ManagerService managers, StaffService staff) {
        this.managers = managers;
        this.staff = staff;
    }

    public Principal requireStaff(HttpServletRequest req) {
        if (managers.isAuthenticated(Cookies.get(req, ManagerService.COOKIE))) return new Principal(true, null);
        return staff.authenticate(Cookies.get(req, StaffService.COOKIE))
                .map(s -> new Principal(false, s.name()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Cần đăng nhập nhân viên"));
    }

    public void requireManager(HttpServletRequest req) {
        managers.require(Cookies.get(req, ManagerService.COOKIE));
    }
}
