package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Account;
import com.favorifoto.queue.entity.AccountRole;
import com.favorifoto.queue.repo.AccountRepository;
import com.favorifoto.queue.service.AuthService.AuthPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Studio-scoped team account management enforcing Owner Admin > Co-Admin > Staff hierarchy
 * and immediate session revocation on password reset, deactivation, or deletion.
 */
@Service
public class TeamService {
    private final AccountRepository accounts;
    private final SessionStore sessions;
    private final Clock clock;

    public TeamService(AccountRepository accounts, SessionStore sessions, Clock clock) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(AuthPrincipal caller) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Account a : accounts.findByStudioIdOrderByCreatedAtAscIdAsc(caller.studioId())) {
            out.add(view(a));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> create(AuthPrincipal caller, String loginIdRaw, String displayNameRaw,
                                      String roleRaw, String password) {
        AccountRole role = parseCreatableRole(caller, roleRaw);
        String loginId = AuthService.normalizeLoginId(loginIdRaw);
        if (loginId.isEmpty() || loginId.length() > 160 || containsWhitespace(loginId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LOGIN_ID",
                    "Tên đăng nhập không hợp lệ (không chứa khoảng trắng)");
        }
        String displayName = displayNameRaw == null ? "" : displayNameRaw.trim();
        if (displayName.isEmpty() || displayName.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DISPLAY_NAME_REQUIRED",
                    "Vui lòng nhập tên hiển thị hợp lệ");
        }
        AuthService.validatePassword(password, minPasswordLength(role));

        if (accounts.existsByLoginId(loginId)) {
            throw new ApiException(HttpStatus.CONFLICT, "LOGIN_ID_TAKEN",
                    "Email hoặc tên đăng nhập này đã được sử dụng");
        }

        Account a = new Account();
        a.setStudioId(caller.studioId());
        a.setRole(role);
        a.setLoginId(loginId);
        a.setDisplayName(displayName);
        a.setPasswordSalt(PasswordHasher.newSalt());
        a.setPasswordHash(PasswordHasher.hash(password, a.getPasswordSalt()));
        a.setCreatedById(caller.accountId());
        a.setActive(true);
        a.setCreatedAt(Instant.now(clock));

        try {
            a = accounts.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "LOGIN_ID_TAKEN",
                    "Email hoặc tên đăng nhập này đã được sử dụng");
        }
        return view(a);
    }

    @Transactional
    public void resetPassword(AuthPrincipal caller, long targetId, String newPassword) {
        Account target = findTargetInStudio(caller, targetId);
        requireCanManage(caller, target);
        AuthService.validatePassword(newPassword, minPasswordLength(target.getRole()));

        target.setPasswordSalt(PasswordHasher.newSalt());
        target.setPasswordHash(PasswordHasher.hash(newPassword, target.getPasswordSalt()));
        accounts.save(target);
        sessions.deleteForAccount(target.getId());
    }

    @Transactional
    public Map<String, Object> update(AuthPrincipal caller, long targetId, String displayNameRaw, Boolean active) {
        Account target = findTargetInStudio(caller, targetId);
        requireCanManage(caller, target);

        if (displayNameRaw != null) {
            String displayName = displayNameRaw.trim();
            if (displayName.isEmpty() || displayName.length() > 120) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "DISPLAY_NAME_REQUIRED",
                        "Vui lòng nhập tên hiển thị hợp lệ");
            }
            target.setDisplayName(displayName);
        }
        boolean revoke = false;
        if (active != null) {
            target.setActive(active);
            if (!active) revoke = true;
        }
        target = accounts.save(target);
        if (revoke) {
            sessions.deleteForAccount(target.getId());
        }
        return view(target);
    }

    @Transactional
    public void delete(AuthPrincipal caller, long targetId) {
        Account target = findTargetInStudio(caller, targetId);
        requireCanManage(caller, target);
        sessions.deleteForAccount(target.getId());
        accounts.delete(target);
    }

    private Account findTargetInStudio(AuthPrincipal caller, long targetId) {
        return accounts.findByIdAndStudioId(targetId, caller.studioId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND",
                        "Không tìm thấy tài khoản trong Studio này"));
    }

    private static AccountRole parseCreatableRole(AuthPrincipal caller, String roleRaw) {
        if (roleRaw == null || roleRaw.isBlank()) {
            return AccountRole.STAFF;
        }
        AccountRole role;
        try {
            role = AccountRole.valueOf(roleRaw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "Vai trò không hợp lệ");
        }
        if (role == AccountRole.OWNER_ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Không thể tạo thêm Chủ quản trị");
        }
        if (role == AccountRole.CO_ADMIN && !caller.isOwnerAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Chỉ Chủ quản trị mới có quyền tạo Đồng quản trị");
        }
        return role;
    }

    private static void requireCanManage(AuthPrincipal caller, Account target) {
        if (target.getRole() == AccountRole.OWNER_ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Không thể thay đổi hoặc xóa tài khoản Chủ quản trị");
        }
        if (target.getRole() == AccountRole.CO_ADMIN && !caller.isOwnerAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Chỉ Chủ quản trị mới có quyền quản lý Đồng quản trị");
        }
        if (target.getId().equals(caller.accountId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Không thể tự thao tác tài khoản của chính mình tại đây");
        }
    }

    private static int minPasswordLength(AccountRole role) {
        return role.isAdmin() ? 8 : 6;
    }

    private static boolean containsWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return true;
        }
        return false;
    }

    private static Map<String, Object> view(Account a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("studioId", a.getStudioId());
        m.put("loginId", a.getLoginId());
        m.put("displayName", a.getDisplayName());
        m.put("role", a.getRole().name());
        m.put("active", a.isActive());
        m.put("createdById", a.getCreatedById());
        m.put("createdAt", a.getCreatedAt() == null ? null : a.getCreatedAt().toString());
        return m;
    }
}
