package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalTime;

/**
 * A Room slot held while a Guest pays (ADR-0004). It is not a Booking: it takes no ticket number and
 * never shows on the board. Package details are copied so later edits cannot change what was agreed.
 */
@Entity
@Table(name = "booking_checkout")
public class BookingCheckout {
    public enum Status { OPEN, AWAITING_VERIFICATION, COMPLETED, CANCELED }

    @Id
    @Column(length = 64)
    private String token;

    @Column(name = "studio_id", nullable = false)
    private Long studioId;

    @Column(name = "operating_day_id", nullable = false)
    private Long operatingDayId;

    @Column(name = "room_id", nullable = false)
    private Long roomId;

    @Column(name = "theme_id")
    private Long themeId;

    @Column(name = "booking_id")
    private Long bookingId;

    @Column(name = "guest_name", nullable = false, length = 120)
    private String guestName;

    @Column(name = "guest_phone", nullable = false, length = 20)
    private String guestPhone;

    @Column(name = "package_name", nullable = false, length = 120)
    private String packageName;

    @Column(name = "shoot_count", nullable = false)
    private int shootCount;

    @Column(name = "price_vnd", nullable = false)
    private long priceVnd;

    @Column(name = "scheduled_start", nullable = false)
    private LocalTime scheduledStart;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(name = "payment_ref", nullable = false, length = 25)
    private String paymentRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "booking_type", nullable = false, length = 16)
    private BookingType bookingType = BookingType.FIXED_TIME;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private Status status = Status.OPEN;

    @Column(name = "transfer_submitted_at")
    private Instant transferSubmittedAt;

    @Column(name = "verified_by_id")
    private Long verifiedById;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "rejected_reason", length = 300)
    private String rejectedReason;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** True while this Checkout still reserves a Fixed-Time slot against other bookings. Live Checkouts never hold a slot. */
    public boolean holdsSlot(Instant now) {
        return bookingType == BookingType.FIXED_TIME
                && (status == Status.OPEN || status == Status.AWAITING_VERIFICATION)
                && now.isBefore(expiresAt);
    }

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public Long getStudioId() { return studioId; }
    public void setStudioId(Long studioId) { this.studioId = studioId; }
    public Long getOperatingDayId() { return operatingDayId; }
    public void setOperatingDayId(Long operatingDayId) { this.operatingDayId = operatingDayId; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public Long getThemeId() { return themeId; }
    public void setThemeId(Long themeId) { this.themeId = themeId; }
    public Long getBookingId() { return bookingId; }
    public void setBookingId(Long bookingId) { this.bookingId = bookingId; }
    public String getGuestName() { return guestName; }
    public void setGuestName(String guestName) { this.guestName = guestName; }
    public String getGuestPhone() { return guestPhone; }
    public void setGuestPhone(String guestPhone) { this.guestPhone = guestPhone; }
    public String getPackageName() { return packageName; }
    public void setPackageName(String packageName) { this.packageName = packageName; }
    public int getShootCount() { return shootCount; }
    public void setShootCount(int shootCount) { this.shootCount = shootCount; }
    public long getPriceVnd() { return priceVnd; }
    public void setPriceVnd(long priceVnd) { this.priceVnd = priceVnd; }
    public LocalTime getScheduledStart() { return scheduledStart; }
    public void setScheduledStart(LocalTime scheduledStart) { this.scheduledStart = scheduledStart; }
    public int getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
    public String getPaymentRef() { return paymentRef; }
    public void setPaymentRef(String paymentRef) { this.paymentRef = paymentRef; }
    public BookingType getBookingType() { return bookingType; }
    public void setBookingType(BookingType bookingType) { this.bookingType = bookingType; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public Instant getTransferSubmittedAt() { return transferSubmittedAt; }
    public void setTransferSubmittedAt(Instant transferSubmittedAt) { this.transferSubmittedAt = transferSubmittedAt; }
    public Long getVerifiedById() { return verifiedById; }
    public void setVerifiedById(Long verifiedById) { this.verifiedById = verifiedById; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
    public String getRejectedReason() { return rejectedReason; }
    public void setRejectedReason(String rejectedReason) { this.rejectedReason = rejectedReason; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
