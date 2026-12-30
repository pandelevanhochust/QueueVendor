package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalTime;

@Entity
@Table(name = "studio")
public class Studio {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "default_open_time", nullable = false)
    private LocalTime defaultOpenTime = LocalTime.of(9, 0);

    @Column(name = "default_close_time", nullable = false)
    private LocalTime defaultCloseTime = LocalTime.of(21, 0);

    @Column(name = "default_tags_seeded", nullable = false)
    private boolean defaultTagsSeeded = false;

    @Column(name = "arrival_window_minutes", nullable = false)
    private int arrivalWindowMinutes = 5;

    @Column(name = "call_timeout_minutes", nullable = false)
    private int callTimeoutMinutes = 3;

    /** Public code in the Guest booking link (/book/{code}). */
    @Column(name = "booking_code", length = 24, unique = true)
    private String bookingCode;

    @Column(name = "online_booking_enabled", nullable = false)
    private boolean onlineBookingEnabled = true;

    @Column(name = "payment_enabled", nullable = false)
    private boolean paymentEnabled = false;

    @Column(name = "bank_bin", length = 6)
    private String bankBin;

    @Column(name = "bank_account_number", length = 19)
    private String bankAccountNumber;

    @Column(name = "bank_account_name", length = 120)
    private String bankAccountName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public LocalTime getDefaultOpenTime() { return defaultOpenTime; }
    public void setDefaultOpenTime(LocalTime defaultOpenTime) { this.defaultOpenTime = defaultOpenTime; }
    public LocalTime getDefaultCloseTime() { return defaultCloseTime; }
    public void setDefaultCloseTime(LocalTime defaultCloseTime) { this.defaultCloseTime = defaultCloseTime; }
    public boolean isDefaultTagsSeeded() { return defaultTagsSeeded; }
    public void setDefaultTagsSeeded(boolean defaultTagsSeeded) { this.defaultTagsSeeded = defaultTagsSeeded; }
    public int getArrivalWindowMinutes() { return arrivalWindowMinutes; }
    public void setArrivalWindowMinutes(int arrivalWindowMinutes) { this.arrivalWindowMinutes = arrivalWindowMinutes; }
    public int getCallTimeoutMinutes() { return callTimeoutMinutes; }
    public void setCallTimeoutMinutes(int callTimeoutMinutes) { this.callTimeoutMinutes = callTimeoutMinutes; }
    public String getBookingCode() { return bookingCode; }
    public void setBookingCode(String bookingCode) { this.bookingCode = bookingCode; }
    public boolean isOnlineBookingEnabled() { return onlineBookingEnabled; }
    public void setOnlineBookingEnabled(boolean onlineBookingEnabled) { this.onlineBookingEnabled = onlineBookingEnabled; }
    public boolean isPaymentEnabled() { return paymentEnabled; }
    public void setPaymentEnabled(boolean paymentEnabled) { this.paymentEnabled = paymentEnabled; }
    public String getBankBin() { return bankBin; }
    public void setBankBin(String bankBin) { this.bankBin = bankBin; }
    public String getBankAccountNumber() { return bankAccountNumber; }
    public void setBankAccountNumber(String bankAccountNumber) { this.bankAccountNumber = bankAccountNumber; }
    public String getBankAccountName() { return bankAccountName; }
    public void setBankAccountName(String bankAccountName) { this.bankAccountName = bankAccountName; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
