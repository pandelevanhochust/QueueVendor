package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.StaffAccount;
import com.favorifoto.queue.repo.StaffAccountRepository;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Staff accounts (created by the manager) and their login sessions. */
@Service
public class StaffService {
    public static final String COOKIE = "favori_staff";
    /** Used to spend the same hashing time when the login name does not exist. */
    private static final String DUMMY_SALT = PasswordHasher.newSalt();

    public record Session(Long staffId, String name) {}
    public record LoginResult(String token, String name) {}

    private final StaffAccountRepository accounts;
    private final SessionStore sessions;
    private final Duration ttl;

    public StaffService(StaffAccountRepository accounts, SessionStore sessions,
                        @Value("${app.staff-session-hours:12}") long ttlHours) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.ttl = Duration.ofHours(ttlHours);
    }

    public Duration ttl() { return ttl; }

    // ---- sessions ------------------------------------------------------------------------------

    public Optional<Session> authenticate(String token) {
        return sessions.find(token, SessionStore.STAFF, ttl).map(i -> new Session(i.staffId(), i.name()));
    }

    public void logout(String token) {
        sessions.delete(token);
    }

    @Transactional
    public LoginResult login(String name, String password) {
        StaffAccount a = name == null ? null : accounts.findByUsername(key(name)).orElse(null);
        if (a == null || password == null) {
            PasswordHasher.hash(password == null ? "" : password, DUMMY_SALT);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Tên hoặc mật khẩu không đúng");
        }
        if (!PasswordHasher.matches(password, a.getSalt(), a.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Tên hoặc mật khẩu không đúng");
        }
        String token = sessions.create(SessionStore.STAFF, a.getId(), a.getName(), ttl);
        return new LoginResult(token, a.getName());
    }

    // ---- account management (manager only; caller enforces) ----------------------------------------

    @Transactional
    public Map<String, Object> create(String name, String password) {
        String display = name == null ? "" : name.trim();
        if (display.isEmpty() || display.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Tên nhân viên không hợp lệ");
        }
        checkPassword(password);
        if (accounts.findByUsername(key(display)).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "Tên nhân viên đã tồn tại");
        }
        StaffAccount a = new StaffAccount();
        a.setUsername(key(display));
        a.setName(display);
        a.setSalt(PasswordHasher.newSalt());
        a.setPasswordHash(PasswordHasher.hash(password, a.getSalt()));
        try {
            accounts.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "Tên nhân viên đã tồn tại");
        }
        return view(a);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (StaffAccount a : accounts.findAllByOrderByNameAsc()) out.add(view(a));
        return out;
    }

    @Transactional
    public void resetPassword(long id, String password) {
        checkPassword(password);
        StaffAccount a = accounts.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân viên"));
        a.setSalt(PasswordHasher.newSalt());
        a.setPasswordHash(PasswordHasher.hash(password, a.getSalt()));
        dropSessions(id);
    }

    @Transactional
    public void delete(long id) {
        if (!accounts.existsById(id)) throw new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân viên");
        accounts.deleteById(id);
        dropSessions(id);
    }

    private void dropSessions(long staffId) {
        sessions.deleteForStaff(staffId);
    }

    private static Map<String, Object> view(StaffAccount a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("name", a.getName());
        return m;
    }

    private static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static void checkPassword(String p) {
        if (p == null || p.length() < 6 || p.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Mật khẩu nhân viên cần có ít nhất 6 ký tự");
        }
    }
}
