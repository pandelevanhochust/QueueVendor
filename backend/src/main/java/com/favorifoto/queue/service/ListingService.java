package com.favorifoto.queue.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.favorifoto.queue.entity.BookingPackage;
import com.favorifoto.queue.entity.Listing;
import com.favorifoto.queue.entity.ListingStatus;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.BookingPackageRepository;
import com.favorifoto.queue.repo.ListingRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.StudioRepository;
import com.favorifoto.queue.storage.ThemeImageStorage;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Owner Admin Listing editor & Platform Admin moderation service (Ticket 06).
 * Reuses {@link ThemeImageStorage} (5 MB JPEG/PNG/WebP upload) and keeps Studio operational state untouched.
 */
@Service
public class ListingService {
    private static final Logger log = LoggerFactory.getLogger(ListingService.class);
    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_GALLERY_IMAGES = 4;
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    private record ImageType(String contentType, String extension) {}

    private final ListingRepository listings;
    private final StudioRepository studios;
    private final RoomRepository rooms;
    private final BookingPackageRepository packages;
    private final ThemeImageStorage storage;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ListingService(
            ListingRepository listings,
            StudioRepository studios,
            RoomRepository rooms,
            BookingPackageRepository packages,
            ThemeImageStorage storage,
            ObjectMapper objectMapper,
            Clock clock) {
        this.listings = listings;
        this.studios = studios;
        this.rooms = rooms;
        this.packages = packages;
        this.storage = storage;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public Map<String, Object> getOwnerListing(long studioId) {
        Studio studio = requireStudio(studioId);
        Listing listing = getOrCreate(studioId);
        return toView(listing, studio);
    }

    @Transactional
    public Map<String, Object> updateOwnerListing(
            long studioId,
            String taglineRaw,
            String addressRaw,
            String districtRaw,
            String cityRaw,
            String descriptionRaw) {
        Studio studio = requireStudio(studioId);
        Listing listing = getOrCreate(studioId);
        if (taglineRaw != null) listing.setTagline(clip(taglineRaw, 160));
        if (addressRaw != null) listing.setAddress(clip(addressRaw, 240));
        if (districtRaw != null) listing.setDistrict(clip(districtRaw, 80));
        if (cityRaw != null) listing.setCity(clip(cityRaw, 80));
        if (descriptionRaw != null) listing.setDescription(clip(descriptionRaw, 2000));
        listing.setUpdatedAt(Instant.now(clock));
        listing = listings.saveAndFlush(listing);
        return toView(listing, studio);
    }

    @Transactional
    public Map<String, Object> uploadImage(long studioId, String slotRaw, byte[] data) {
        Studio studio = requireStudio(studioId);
        Listing listing = getOrCreate(studioId);
        String slot = slotRaw == null ? "" : slotRaw.trim().toLowerCase();
        if (!slot.equals("cover") && !slot.equals("gallery")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_SLOT",
                    "Loại ảnh phải là cover hoặc gallery");
        }
        if (data == null || data.length == 0 || data.length > MAX_IMAGE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_TOO_LARGE", Map.of("maxMb", 5),
                    "Ảnh phải có dung lượng tối đa 5 MB");
        }
        ImageType type = sniff(data);
        List<String> gallery = new ArrayList<>(readGalleryKeys(listing.getGalleryJson()));
        if (slot.equals("gallery") && gallery.size() >= MAX_GALLERY_IMAGES) {
            throw new ApiException(HttpStatus.CONFLICT, "GALLERY_LIMIT_REACHED",
                    Map.of("max", MAX_GALLERY_IMAGES),
                    "Thư viện ảnh chỉ tối đa " + MAX_GALLERY_IMAGES + " ảnh");
        }

        String key = "listings/%d/%s-%s.%s".formatted(
                studioId, slot, PublicTokens.readable(10).toLowerCase(), type.extension());
        try {
            storage.put(key, data, type.contentType());
        } catch (RuntimeException e) {
            log.error("Uploading listing image {} failed", key, e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "IMAGE_UPLOAD_FAILED",
                    "Không tải được ảnh lên. Vui lòng thử lại");
        }

        if (slot.equals("cover")) {
            String prev = listing.getCoverImageKey();
            listing.setCoverImageKey(key);
            deleteImageAfterCommit(prev);
        } else {
            gallery.add(key);
            listing.setGalleryJson(writeGalleryKeys(gallery));
        }
        listing.setUpdatedAt(Instant.now(clock));
        listing = listings.saveAndFlush(listing);
        return toView(listing, studio);
    }

    @Transactional
    public Map<String, Object> removeImage(long studioId, String slotRaw, String imageKey) {
        Studio studio = requireStudio(studioId);
        Listing listing = getOrCreate(studioId);
        String slot = slotRaw == null ? "" : slotRaw.trim().toLowerCase();
        if (slot.equals("cover")) {
            String prev = listing.getCoverImageKey();
            listing.setCoverImageKey(null);
            deleteImageAfterCommit(prev);
        } else if (slot.equals("gallery")) {
            List<String> gallery = new ArrayList<>(readGalleryKeys(listing.getGalleryJson()));
            if (imageKey != null && gallery.remove(imageKey)) {
                listing.setGalleryJson(writeGalleryKeys(gallery));
                deleteImageAfterCommit(imageKey);
            }
        } else {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_SLOT",
                    "Loại ảnh phải là cover hoặc gallery");
        }
        listing.setUpdatedAt(Instant.now(clock));
        listing = listings.saveAndFlush(listing);
        return toView(listing, studio);
    }

    @Transactional
    public Map<String, Object> submitListing(long studioId) {
        Studio studio = requireStudio(studioId);
        Listing listing = getOrCreate(studioId);
        if (!listing.getStatus().canSubmit()) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_LISTING_TRANSITION",
                    "Hồ sơ hiện không ở trạng thái Nháp hoặc Bị từ chối để gửi duyệt");
        }
        if (listing.getAddress().isBlank() || listing.getDistrict().isBlank()
                || listing.getCity().isBlank() || listing.getDescription().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LISTING_INCOMPLETE",
                    "Vui lòng điền đầy đủ địa chỉ, quận/huyện, thành phố và mô tả Studio trước khi gửi duyệt");
        }
        Instant now = Instant.now(clock);
        listing.setStatus(ListingStatus.SUBMITTED);
        listing.setVisible(false);
        listing.setReviewNote(null);
        listing.setSubmittedAt(now);
        listing.setUpdatedAt(now);
        listing = listings.saveAndFlush(listing);
        return toView(listing, studio);
    }

    @Transactional
    public Map<String, Object> setVisibility(long studioId, boolean visible) {
        Studio studio = requireStudio(studioId);
        Listing listing = getOrCreate(studioId);
        if (!listing.getStatus().canToggleVisible()) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_NOT_APPROVED",
                    "Chỉ có thể bật hoặc tắt hiển thị khi Hồ sơ đã được duyệt");
        }
        listing.setVisible(visible);
        listing.setUpdatedAt(Instant.now(clock));
        listing = listings.saveAndFlush(listing);
        return toView(listing, studio);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listForPlatform(String statusFilterRaw) {
        List<Listing> rows;
        if (statusFilterRaw != null && !statusFilterRaw.isBlank() && !statusFilterRaw.equalsIgnoreCase("ALL")) {
            ListingStatus filter;
            try {
                filter = ListingStatus.valueOf(statusFilterRaw.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                        Map.of("field", "status"), "Trạng thái lọc không hợp lệ");
            }
            rows = listings.findByStatusOrderBySubmittedAtAscIdAsc(filter);
        } else {
            rows = listings.findAllByOrderByUpdatedAtDescIdDesc();
        }
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Listing l : rows) {
            Studio s = studios.findById(l.getStudioId()).orElse(null);
            if (s != null) {
                out.add(toView(l, s));
            }
        }
        return out;
    }

    @Transactional
    public Map<String, Object> reviewListing(long listingId, long platformAdminId, String actionRaw, String reviewNoteRaw) {
        Listing listing = listings.findById(listingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND",
                        "Không tìm thấy Hồ sơ Studio này"));
        Studio studio = requireStudio(listing.getStudioId());

        ListingStatus next = listing.getStatus().transitionByPlatformAction(actionRaw);
        String note = reviewNoteRaw == null ? "" : reviewNoteRaw.trim();
        if (note.length() > 500) note = note.substring(0, 500);
        if (next == ListingStatus.REJECTED && note.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REVIEW_NOTE_REQUIRED",
                    "Vui lòng nhập lý do từ chối để Chủ Studio có thể chỉnh sửa");
        }

        Instant now = Instant.now(clock);
        listing.setStatus(next);
        listing.setVisible(next == ListingStatus.APPROVED);
        listing.setReviewedById(platformAdminId);
        listing.setReviewedAt(now);
        listing.setReviewNote(note.isEmpty() ? null : note);
        listing.setUpdatedAt(now);
        listing = listings.saveAndFlush(listing);
        return toView(listing, studio);
    }

    /** Deletes a Studio's Listing row and schedules cleanup of its stored cover/gallery images after commit. */
    @Transactional
    public void deleteForStudio(long studioId) {
        listings.findByStudioId(studioId).ifPresent(l -> {
            deleteImageAfterCommit(l.getCoverImageKey());
            for (String key : readGalleryKeys(l.getGalleryJson())) {
                deleteImageAfterCommit(key);
            }
            listings.deleteByStudioId(studioId);
        });
    }

    public String publicImageUrl(String key) {
        return key == null || key.isBlank() ? null : storage.publicUrl(key);
    }

    public List<String> readGalleryKeys(String galleryJson) {
        if (galleryJson == null || galleryJson.isBlank()) return List.of();
        try {
            List<String> keys = objectMapper.readValue(galleryJson, STRING_LIST);
            return keys == null ? List.of() : keys;
        } catch (Exception e) {
            return List.of();
        }
    }

    private String writeGalleryKeys(List<String> keys) {
        try {
            return objectMapper.writeValueAsString(keys);
        } catch (Exception e) {
            return "[]";
        }
    }

    private Listing getOrCreate(long studioId) {
        return listings.findByStudioId(studioId).orElseGet(() -> {
            Listing l = new Listing();
            l.setStudioId(studioId);
            l.setStatus(ListingStatus.DRAFT);
            l.setVisible(false);
            l.setUpdatedAt(Instant.now(clock));
            return listings.saveAndFlush(l);
        });
    }

    private Studio requireStudio(long studioId) {
        return studios.findById(studioId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy Studio"));
    }

    public Map<String, Object> toView(Listing l, Studio studio) {
        List<Room> activeRooms = rooms.findByStudioIdAndActiveOrderByDisplayOrderAscIdAsc(studio.getId(), true);
        Long startingPrice = packages.findByStudioIdOrderByDisplayOrderAscIdAsc(studio.getId()).stream()
                .filter(BookingPackage::isActive)
                .map(BookingPackage::getPriceVnd)
                .min(Long::compareTo)
                .orElse(null);

        List<Map<String, Object>> gallery = new ArrayList<>();
        for (String key : readGalleryKeys(l.getGalleryJson())) {
            gallery.add(Map.of("key", key, "url", storage.publicUrl(key)));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", l.getId());
        out.put("studioId", studio.getId());
        out.put("studioName", studio.getName());
        out.put("bookingCode", studio.getBookingCode());
        out.put("onlineBookingEnabled", studio.isOnlineBookingEnabled());
        out.put("activeRoomCount", activeRooms.size());
        out.put("startingPriceVnd", startingPrice);
        out.put("status", l.getStatus().name());
        out.put("visible", l.isVisible());
        out.put("tagline", l.getTagline());
        out.put("address", l.getAddress());
        out.put("district", l.getDistrict());
        out.put("city", l.getCity());
        out.put("description", l.getDescription());
        out.put("coverImageKey", l.getCoverImageKey());
        out.put("coverImageUrl", publicImageUrl(l.getCoverImageKey()));
        out.put("gallery", gallery);
        out.put("reviewNote", l.getReviewNote());
        out.put("submittedAt", l.getSubmittedAt() != null ? l.getSubmittedAt().toString() : null);
        out.put("reviewedAt", l.getReviewedAt() != null ? l.getReviewedAt().toString() : null);
        out.put("updatedAt", l.getUpdatedAt() != null ? l.getUpdatedAt().toString() : null);
        return out;
    }

    private void deleteImageAfterCommit(String key) {
        if (key == null || key.isBlank()) return;
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            try {
                storage.delete(key);
            } catch (RuntimeException e) {
                log.warn("Could not delete listing image {}", key, e);
            }
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    storage.delete(key);
                } catch (RuntimeException e) {
                    log.warn("Could not delete listing image {}", key, e);
                }
            }
        });
    }

    private static String clip(String raw, int max) {
        String s = raw == null ? "" : raw.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static ImageType sniff(byte[] d) {
        if (d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) {
            return new ImageType("image/jpeg", "jpg");
        }
        if (d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') {
            return new ImageType("image/png", "png");
        }
        if (d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') {
            return new ImageType("image/webp", "webp");
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_TYPE_UNSUPPORTED", "Chỉ nhận ảnh JPEG, PNG hoặc WebP");
    }
}
