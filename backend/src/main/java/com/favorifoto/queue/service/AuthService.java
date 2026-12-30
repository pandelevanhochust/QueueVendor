package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Account;
import com.favorifoto.queue.entity.AccountRole;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.entity.TaskTag;
import com.favorifoto.queue.repo.AccountRepository;
import com.favorifoto.queue.repo.BookingCheckoutRepository;
import com.favorifoto.queue.repo.BookingPackageRepository;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.OperatingDayRepository;
import com.favorifoto.queue.repo.QrLinkRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.RoomThemeRepository;
import com.favorifoto.queue.repo.SessionEventRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.repo.ShiftRepository;
import com.favorifoto.queue.repo.StudioRepository;
import com.favorifoto.queue.repo.StudioTaskCompletionRepository;
import com.favorifoto.queue.repo.StudioTaskRepository;
import com.favorifoto.queue.repo.TaskTagRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Multi-studio Sign-Up, Unified Login, session authentication, and in-app password management. */
@Service
public class AuthService {
    public static final String COOKIE = "favori_session";
    private static final String DUMMY_SALT = PasswordHasher.newSalt();
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    public record AuthPrincipal(
            long accountId,
            Long studioIdOrNull,
            AccountRole role,
            String displayName,
            String loginId,
            String studioName,
            LocalTime defaultOpenTime,
            LocalTime defaultCloseTime) {
        public long studioId() {
            if (studioIdOrNull == null) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Tài khoản Quản trị nền tảng không có ngữ cảnh Studio");
            }
            return studioIdOrNull;
        }
        public boolean isAdmin() { return role.isAdmin(); }
        public boolean isOwnerAdmin() { return role.isOwnerAdmin(); }
        public boolean isStaff() { return role == AccountRole.STAFF; }
        public boolean isPlatformAdmin() { return role.isPlatformAdmin(); }
    }

    public record AuthResult(String token, AuthPrincipal principal) {}

    private final StudioRepository studios;
    private final AccountRepository accounts;
    private final SessionStore sessions;
    private final QrLinkRepository qrLinks;
    private final SessionRepository queueSessions;
    private final SessionEventRepository sessionEvents;
    private final BookingRepository bookings;
    private final ShiftRepository shifts;
    private final StudioTaskCompletionRepository taskCompletions;
    private final StudioTaskRepository studioTasks;
    private final TaskTagRepository taskTags;
    private final OperatingDayRepository operatingDays;
    private final RoomRepository rooms;
    private final BookingCheckoutRepository checkouts;
    private final RoomReservationService roomReservations;
    private final BookingPackageRepository packages;
    private final RoomThemeRepository themes;
    private final RoomThemeService themeService;
    private final ListingService listingService;
    private final Clock clock;
    private final Duration ttl;

    public AuthService(
            StudioRepository studios,
            AccountRepository accounts,
            SessionStore sessions,
            QrLinkRepository qrLinks,
            SessionRepository queueSessions,
            SessionEventRepository sessionEvents,
            BookingRepository bookings,
            ShiftRepository shifts,
            StudioTaskCompletionRepository taskCompletions,
            StudioTaskRepository studioTasks,
            TaskTagRepository taskTags,
            OperatingDayRepository operatingDays,
            RoomRepository rooms,
            BookingCheckoutRepository checkouts,
            RoomReservationService roomReservations,
            BookingPackageRepository packages,
            RoomThemeRepository themes,
            RoomThemeService themeService,
            ListingService listingService,
            Clock clock,
            @Value("${app.session-hours:12}") long ttlHours) {
        this.studios = studios;
        this.accounts = accounts;
        this.sessions = sessions;
        this.qrLinks = qrLinks;
        this.queueSessions = queueSessions;
        this.sessionEvents = sessionEvents;
        this.bookings = bookings;
        this.shifts = shifts;
        this.taskCompletions = taskCompletions;
        this.studioTasks = studioTasks;
        this.taskTags = taskTags;
        this.operatingDays = operatingDays;
        this.rooms = rooms;
        this.checkouts = checkouts;
        this.roomReservations = roomReservations;
        this.packages = packages;
        this.themes = themes;
        this.themeService = themeService;
        this.listingService = listingService;
        this.clock = clock;
        this.ttl = Duration.ofHours(ttlHours);
    }

    public Duration ttl() { return ttl; }

    public static String normalizeLoginId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public Optional<AuthPrincipal> authenticate(String token) {
        return sessions.find(token, ttl).flatMap(info -> {
            if (info.role() == AccountRole.PLATFORM_ADMIN) {
                Optional<Account> accOpt = accounts.findById(info.accountId())
                        .filter(a -> a.isActive() && a.getRole() == AccountRole.PLATFORM_ADMIN && a.getStudioId() == null);
                if (accOpt.isEmpty()) {
                    sessions.delete(token);
                    return Optional.empty();
                }
                return Optional.of(toPlatformPrincipal(accOpt.get()));
            }
            if (info.studioId() == null) {
                sessions.delete(token);
                return Optional.empty();
            }
            Optional<Account> accOpt = accounts.findByIdAndStudioId(info.accountId(), info.studioId());
            if (accOpt.isEmpty() || !accOpt.get().isActive()) {
                sessions.delete(token);
                return Optional.empty();
            }
            Optional<Studio> studioOpt = studios.findById(info.studioId());
            if (studioOpt.isEmpty()) {
                sessions.delete(token);
                return Optional.empty();
            }
            return Optional.of(toPrincipal(accOpt.get(), studioOpt.get()));
        });
    }

    @Transactional
    public AuthResult signUp(String studioNameRaw, String ownerNameRaw, String emailRaw, String password, String requestedRole) {
        if (requestedRole != null && !requestedRole.isBlank()
                && !requestedRole.trim().equalsIgnoreCase(AccountRole.OWNER_ADMIN.name())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SELF_REGISTRATION_FORBIDDEN",
                    "Chỉ Chủ quản trị mới có thể đăng ký Studio mới; nhân viên do quản trị viên tạo");
        }
        String studioName = studioNameRaw == null ? "" : studioNameRaw.trim();
        if (studioName.isEmpty() || studioName.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STUDIO_NAME_REQUIRED",
                    "Vui lòng nhập tên Studio hợp lệ");
        }
        String ownerName = ownerNameRaw == null ? "" : ownerNameRaw.trim();
        if (ownerName.isEmpty() || ownerName.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DISPLAY_NAME_REQUIRED",
                    "Vui lòng nhập tên hiển thị hợp lệ");
        }
        String loginId = normalizeLoginId(emailRaw);
        if (loginId.isEmpty() || loginId.length() > 160 || !EMAIL_PATTERN.matcher(loginId).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL",
                    "Vui lòng nhập địa chỉ email hợp lệ");
        }
        validatePassword(password, 8);

        if (accounts.existsByLoginId(loginId)) {
            throw new ApiException(HttpStatus.CONFLICT, "LOGIN_ID_TAKEN",
                    "Email hoặc tên đăng nhập này đã được sử dụng");
        }

        Instant now = Instant.now(clock);
        Studio studio = new Studio();
        studio.setName(studioName);
        studio.setDefaultOpenTime(LocalTime.of(9, 0));
        studio.setDefaultCloseTime(LocalTime.of(21, 0));
        studio.setDefaultTagsSeeded(true);
        studio.setCreatedAt(now);
        studio = studios.saveAndFlush(studio);

        // Seed default colored "Cleaning" Task Tag once per Studio (removable by Admin/Co-Admin)
        TaskTag defaultCleaningTag = new TaskTag();
        defaultCleaningTag.setStudioId(studio.getId());
        defaultCleaningTag.setName(TaskTagService.DEFAULT_CLEANING_TAG_NAME);
        defaultCleaningTag.setColor(TaskTagService.DEFAULT_CLEANING_TAG_COLOR);
        defaultCleaningTag.setCreatedAt(now);
        taskTags.saveAndFlush(defaultCleaningTag);

        Account owner = new Account();
        owner.setStudioId(studio.getId());
        owner.setRole(AccountRole.OWNER_ADMIN);
        owner.setLoginId(loginId);
        owner.setDisplayName(ownerName);
        owner.setPasswordSalt(PasswordHasher.newSalt());
        owner.setPasswordHash(PasswordHasher.hash(password, owner.getPasswordSalt()));
        owner.setCreatedById(null);
        owner.setActive(true);
        owner.setCreatedAt(now);
        try {
            owner = accounts.saveAndFlush(owner);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "LOGIN_ID_TAKEN",
                    "Email hoặc tên đăng nhập này đã được sử dụng");
        }

        String token = sessions.create(owner.getId(), studio.getId(), owner.getRole(), ttl);
        return new AuthResult(token, toPrincipal(owner, studio));
    }

    @Transactional
    public AuthResult login(String loginIdRaw, String password) {
        String loginId = normalizeLoginId(loginIdRaw);
        Account acc = loginId.isEmpty() ? null : accounts.findByLoginId(loginId).orElse(null);
        if (acc == null || !acc.isActive() || password == null) {
            PasswordHasher.hash(password == null ? "" : password, DUMMY_SALT);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                    "Tên đăng nhập hoặc mật khẩu không đúng");
        }
        if (!PasswordHasher.matches(password, acc.getPasswordSalt(), acc.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                    "Tên đăng nhập hoặc mật khẩu không đúng");
        }
        if (acc.getRole() == AccountRole.PLATFORM_ADMIN) {
            String token = sessions.create(acc.getId(), null, acc.getRole(), ttl);
            return new AuthResult(token, toPlatformPrincipal(acc));
        }
        Studio studio = studios.findById(acc.getStudioId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                        "Tên đăng nhập hoặc mật khẩu không đúng"));
        String token = sessions.create(acc.getId(), studio.getId(), acc.getRole(), ttl);
        return new AuthResult(token, toPrincipal(acc, studio));
    }

    @Transactional
    public void logout(String token) {
        sessions.delete(token);
    }

    /**
     * Changes the signed-in account's own password, revokes all prior sessions for that account,
     * and returns a fresh session token so the caller stays signed in seamlessly.
     */
    @Transactional
    public String changeOwnPassword(AuthPrincipal caller, String currentPassword, String newPassword) {
        Account acc = (caller.isPlatformAdmin()
                ? accounts.findById(caller.accountId())
                : accounts.findByIdAndStudioId(caller.accountId(), caller.studioId()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED",
                        "Vui lòng đăng nhập để tiếp tục"));
        if (currentPassword == null || !PasswordHasher.matches(currentPassword, acc.getPasswordSalt(), acc.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD",
                    "Mật khẩu hiện tại không đúng");
        }
        int minLen = (acc.getRole().isAdmin() || acc.getRole().isPlatformAdmin()) ? 8 : 6;
        validatePassword(newPassword, minLen);

        acc.setPasswordSalt(PasswordHasher.newSalt());
        acc.setPasswordHash(PasswordHasher.hash(newPassword, acc.getPasswordSalt()));
        accounts.save(acc);

        sessions.deleteForAccount(acc.getId());
        return sessions.create(acc.getId(), acc.getStudioId(), acc.getRole(), ttl);
    }

    @Transactional
    public void deleteStudio(AuthPrincipal owner) {
        if (!owner.isOwnerAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Chỉ Chủ quản trị mới có quyền xóa Studio");
        }
        long studioId = owner.studioId();
        // Delete child rows in explicit dependency order (portable across H2 and PostgreSQL;
        // avoids session.room_id FK violation when deleting Studio + Rooms together).
        themeService.imageKeys(studioId, null).forEach(themeService::deleteImageAfterCommit);
        listingService.deleteForStudio(studioId);
        sessionEvents.deleteByStudioId(studioId);
        roomReservations.deleteByStudioId(studioId);
        checkouts.deleteByStudioId(studioId);
        packages.deleteByStudioId(studioId);
        qrLinks.deleteByStudioId(studioId);
        queueSessions.deleteByStudioId(studioId);
        bookings.deleteByStudioId(studioId);
        shifts.deleteByStudioId(studioId);
        taskCompletions.deleteByStudioId(studioId);
        studioTasks.deleteByStudioId(studioId);
        taskTags.deleteByStudioId(studioId);
        operatingDays.deleteByStudioId(studioId);
        themes.deleteByStudioId(studioId);
        rooms.deleteByStudioId(studioId);
        sessions.deleteForStudio(studioId);
        accounts.clearCreatedByForStudio(studioId);
        accounts.deleteByStudioId(studioId);
        studios.deleteById(studioId);
    }

    public static void validatePassword(String password, int minLength) {
        if (password == null || password.length() < minLength || password.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_TOO_SHORT",
                    Map.of("min", minLength),
                    "Mật khẩu cần có ít nhất " + minLength + " ký tự");
        }
    }

    public static Map<String, Object> sessionPayload(AuthPrincipal p) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (p == null) {
            out.put("authenticated", false);
            out.put("account", null);
            out.put("studio", null);
            return out;
        }
        out.put("authenticated", true);
        Map<String, Object> acc = new LinkedHashMap<>();
        acc.put("id", p.accountId());
        acc.put("studioId", p.studioIdOrNull());
        acc.put("loginId", p.loginId());
        acc.put("displayName", p.displayName());
        acc.put("role", p.role().name());
        acc.put("active", true);
        out.put("account", acc);

        if (p.isPlatformAdmin() || p.studioIdOrNull() == null) {
            out.put("studio", null);
        } else {
            Map<String, Object> studio = new LinkedHashMap<>();
            studio.put("id", p.studioIdOrNull());
            studio.put("name", p.studioName());
            studio.put("defaultOpenTime", HHMM.format(p.defaultOpenTime()));
            studio.put("defaultCloseTime", HHMM.format(p.defaultCloseTime()));
            out.put("studio", studio);
        }
        return out;
    }

    private static AuthPrincipal toPlatformPrincipal(Account acc) {
        return new AuthPrincipal(
                acc.getId(),
                null,
                acc.getRole(),
                acc.getDisplayName(),
                acc.getLoginId(),
                null,
                null,
                null);
    }

    private static AuthPrincipal toPrincipal(Account acc, Studio studio) {
        return new AuthPrincipal(
                acc.getId(),
                studio.getId(),
                acc.getRole(),
                acc.getDisplayName(),
                acc.getLoginId(),
                studio.getName(),
                studio.getDefaultOpenTime(),
                studio.getDefaultCloseTime());
    }
}
