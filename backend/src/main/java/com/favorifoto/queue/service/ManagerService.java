package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.ManagerAccount;
import com.favorifoto.queue.repo.ManagerAccountRepository;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ManagerService {
    public static final String COOKIE = "favori_manager";

    private final ManagerAccountRepository accounts;
    private final SessionStore sessions;
    private final Duration ttl;

    public ManagerService(ManagerAccountRepository accounts, SessionStore sessions,
                          @Value("${app.manager-session-hours:12}") long ttlHours) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.ttl = Duration.ofHours(ttlHours);
    }

    public Duration ttl() { return ttl; }

    public boolean configured() { return accounts.existsById(ManagerAccount.ID); }

    /** True when the token maps to a live manager session (expiry slides). */
    public boolean isAuthenticated(String token) {
        return sessions.find(token, SessionStore.MANAGER, ttl).isPresent();
    }

    public void require(String token) {
        if (!isAuthenticated(token)) throw new ApiException(HttpStatus.UNAUTHORIZED, "Cần đăng nhập quản lý");
    }

    /** @return new session token */
    @Transactional
    public String setup(String password) {
        checkPassword(password);
        if (accounts.existsById(ManagerAccount.ID)) {
            throw new ApiException(HttpStatus.CONFLICT, "Quản lý đã được thiết lập");
        }
        ManagerAccount a = new ManagerAccount();
        a.setSalt(PasswordHasher.newSalt());
        a.setPasswordHash(PasswordHasher.hash(password, a.getSalt()));
        accounts.save(a);
        return newSession();
    }

    @Transactional
    public String login(String password) {
        checkPassword(password);
        ManagerAccount a = accounts.findById(ManagerAccount.ID)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Hãy tạo mật khẩu quản lý trước"));
        if (!PasswordHasher.matches(password, a.getSalt(), a.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Mật khẩu không đúng");
        }
        return newSession();
    }

    public void logout(String token) {
        sessions.delete(token);
    }

    private String newSession() {
        return sessions.create(SessionStore.MANAGER, null, null, ttl);
    }

    private static void checkPassword(String p) {
        if (p == null || p.length() < 8) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Mật khẩu cần có ít nhất 8 ký tự");
        }
    }
}
