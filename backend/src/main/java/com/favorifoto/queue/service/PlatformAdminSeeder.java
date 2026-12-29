package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Account;
import com.favorifoto.queue.entity.AccountRole;
import com.favorifoto.queue.repo.AccountRepository;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotently seeds the Platform Admin account on startup (outside public sign-up).
 * Defaults to login {@code admin} / password {@code admin}, overridable via
 * {@code PLATFORM_ADMIN_LOGIN} and {@code PLATFORM_ADMIN_PASSWORD}.
 */
@Component
public class PlatformAdminSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(PlatformAdminSeeder.class);

    private final AccountRepository accounts;
    private final Clock clock;
    private final String defaultLogin;
    private final String defaultPassword;

    public PlatformAdminSeeder(
            AccountRepository accounts,
            Clock clock,
            @Value("${PLATFORM_ADMIN_LOGIN:admin}") String defaultLogin,
            @Value("${PLATFORM_ADMIN_PASSWORD:admin}") String defaultPassword) {
        this.accounts = accounts;
        this.clock = clock;
        this.defaultLogin = defaultLogin;
        this.defaultPassword = defaultPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String normalized = AuthService.normalizeLoginId(defaultLogin);
        if (normalized.isEmpty() || defaultPassword == null || defaultPassword.isEmpty()) {
            return;
        }
        if (accounts.findByLoginId(normalized).isPresent()) {
            return;
        }
        Account admin = new Account();
        admin.setStudioId(null);
        admin.setRole(AccountRole.PLATFORM_ADMIN);
        admin.setLoginId(normalized);
        admin.setDisplayName("Platform Admin");
        String salt = PasswordHasher.newSalt();
        admin.setPasswordSalt(salt);
        admin.setPasswordHash(PasswordHasher.hash(defaultPassword, salt));
        admin.setActive(true);
        admin.setCreatedAt(Instant.now(clock));
        accounts.saveAndFlush(admin);
        log.info("Seeded Platform Admin account '{}'", normalized);
    }
}
