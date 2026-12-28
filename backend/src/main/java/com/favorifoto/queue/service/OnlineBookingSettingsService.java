package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.BookingPackage;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.BookingPackageRepository;
import com.favorifoto.queue.repo.StudioRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What a business configures for its Booking Link: on/off, online payment, bank account and Packages. */
@Service
public class OnlineBookingSettingsService {
    private static final int BOOKING_CODE_LENGTH = 10;
    private static final int MAX_PACKAGES = 30;
    /** VietQR amounts are capped at 13 characters; this stays well inside and catches typing slips. */
    private static final long MAX_PRICE_VND = 100_000_000L;

    /** Null fields mean "leave as is". */
    public record SettingsInput(Boolean onlineBookingEnabled, Boolean paymentEnabled,
                                String bankBin, String bankAccountNumber, String bankAccountName) {}

    /** Null fields mean "leave as is" on update and "use the default" on create. */
    public record PackageInput(String name, String description, Integer shootCount, Long priceVnd, Boolean active) {}

    private final StudioRepository studios;
    private final BookingPackageRepository packages;
    private final Clock clock;

    public OnlineBookingSettingsService(StudioRepository studios, BookingPackageRepository packages, Clock clock) {
        this.studios = studios;
        this.packages = packages;
        this.clock = clock;
    }

    /** Creates the Booking Link code the first time a business opens these settings. */
    @Transactional
    public Map<String, Object> getSettings(long studioId) {
        return toView(ensureCode(lockStudio(studioId)));
    }

    @Transactional
    public Map<String, Object> updateSettings(long studioId, SettingsInput in) {
        Studio studio = ensureCode(lockStudio(studioId));
        if (in.onlineBookingEnabled() != null) studio.setOnlineBookingEnabled(in.onlineBookingEnabled());
        if (in.bankBin() != null) studio.setBankBin(blankToNull(in.bankBin()));
        if (in.bankAccountNumber() != null) {
            studio.setBankAccountNumber(blankToNull(in.bankAccountNumber().replaceAll("[\\s.-]", "")));
        }
        if (in.bankAccountName() != null) studio.setBankAccountName(blankToNull(in.bankAccountName()));
        if (in.paymentEnabled() != null) studio.setPaymentEnabled(in.paymentEnabled());
        requireValidBank(studio);
        return toView(studios.save(studio));
    }

    /** Replaces the link, so the old one stops working (for example after it was shared by mistake). */
    @Transactional
    public Map<String, Object> regenerateCode(long studioId) {
        Studio studio = lockStudio(studioId);
        studio.setBookingCode(PublicTokens.readable(BOOKING_CODE_LENGTH));
        return toView(studios.save(studio));
    }

    @Transactional
    public Map<String, Object> createPackage(long studioId, PackageInput in) {
        List<BookingPackage> existing = packages.findByStudioIdOrderByDisplayOrderAscIdAsc(studioId);
        if (existing.size() >= MAX_PACKAGES) {
            throw new ApiException(HttpStatus.CONFLICT, "PACKAGE_LIMIT_REACHED", Map.of("max", MAX_PACKAGES),
                    "Studio đã đạt số gói chụp tối đa");
        }
        BookingPackage p = new BookingPackage();
        p.setStudioId(studioId);
        p.setCreatedAt(Instant.now(clock));
        p.setDisplayOrder(existing.isEmpty() ? 0 : existing.get(existing.size() - 1).getDisplayOrder() + 1);
        p.setName("");
        apply(p, in);
        if (p.getName().isEmpty()) throw nameRequired();
        return toView(packages.save(p));
    }

    @Transactional
    public Map<String, Object> updatePackage(long studioId, long packageId, PackageInput in) {
        BookingPackage p = findPackage(studioId, packageId);
        apply(p, in);
        return toView(packages.save(p));
    }

    /** Safe at any time: Bookings and Checkouts keep their own copy of the Package name and price. */
    @Transactional
    public void deletePackage(long studioId, long packageId) {
        packages.delete(findPackage(studioId, packageId));
    }

    static Map<String, Object> toView(BookingPackage p) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", p.getId());
        out.put("name", p.getName());
        out.put("description", p.getDescription());
        out.put("shootCount", p.getShootCount());
        out.put("priceVnd", p.getPriceVnd());
        out.put("active", p.isActive());
        out.put("displayOrder", p.getDisplayOrder());
        return out;
    }

    private Map<String, Object> toView(Studio s) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bookingCode", s.getBookingCode());
        out.put("onlineBookingEnabled", s.isOnlineBookingEnabled());
        out.put("paymentEnabled", s.isPaymentEnabled());
        out.put("bankBin", s.getBankBin());
        out.put("bankAccountNumber", s.getBankAccountNumber());
        out.put("bankAccountName", s.getBankAccountName());
        out.put("leadMinutes", GuestBookingService.LEAD_MINUTES);
        out.put("holdMinutes", GuestBookingService.HOLD_MINUTES);
        out.put("packages", packages.findByStudioIdOrderByDisplayOrderAscIdAsc(s.getId()).stream()
                .map(OnlineBookingSettingsService::toView).toList());
        return out;
    }

    private Studio lockStudio(long studioId) {
        return studios.lockById(studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));
    }

    private Studio ensureCode(Studio studio) {
        if (studio.getBookingCode() == null) {
            studio.setBookingCode(PublicTokens.readable(BOOKING_CODE_LENGTH));
            studios.save(studio);
        }
        return studio;
    }

    private BookingPackage findPackage(long studioId, long packageId) {
        return packages.findByIdAndStudioId(packageId, studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PACKAGE_NOT_FOUND",
                        "Không tìm thấy gói chụp này"));
    }

    private static void apply(BookingPackage p, PackageInput in) {
        if (in.name() != null) {
            String name = in.name().trim();
            if (name.isEmpty() || name.length() > 120) throw nameRequired();
            p.setName(name);
        }
        if (in.description() != null) {
            String d = in.description().trim();
            p.setDescription(d.length() > 500 ? d.substring(0, 500) : d);
        }
        if (in.shootCount() != null) {
            if (in.shootCount() < 1 || in.shootCount() > SessionDurationPolicy.MAX_SHOOTS) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SHOOT_COUNT",
                        Map.of("max", SessionDurationPolicy.MAX_SHOOTS), "Số lượt chụp không hợp lệ");
            }
            p.setShootCount(in.shootCount());
        }
        if (in.priceVnd() != null) {
            if (in.priceVnd() < 0 || in.priceVnd() > MAX_PRICE_VND) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE", Map.of("max", MAX_PRICE_VND),
                        "Giá gói chụp không hợp lệ");
            }
            p.setPriceVnd(in.priceVnd());
        }
        if (in.active() != null) p.setActive(in.active());
    }

    private static ApiException nameRequired() {
        return new ApiException(HttpStatus.BAD_REQUEST, "PACKAGE_NAME_REQUIRED", "Vui lòng nhập tên gói chụp hợp lệ");
    }

    private static void requireValidBank(Studio s) {
        boolean binOk = s.getBankBin() == null || s.getBankBin().matches("\\d{6}");
        boolean numberOk = s.getBankAccountNumber() == null || s.getBankAccountNumber().matches("[0-9A-Za-z]{4,19}");
        boolean nameOk = s.getBankAccountName() == null || s.getBankAccountName().length() <= 120;
        boolean complete = s.getBankBin() != null && s.getBankAccountNumber() != null && s.getBankAccountName() != null;
        if (!binOk || !numberOk || !nameOk || (s.isPaymentEnabled() && !complete)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_DETAILS_INVALID",
                    "Vui lòng nhập đúng ngân hàng, số tài khoản và tên chủ tài khoản để bật thanh toán");
        }
    }

    private static String blankToNull(String raw) {
        String s = raw.trim();
        return s.isEmpty() ? null : s;
    }
}
