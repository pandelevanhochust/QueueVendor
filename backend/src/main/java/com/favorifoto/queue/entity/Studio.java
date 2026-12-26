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

    @Column(name = "cleaning_enabled", nullable = false)
    private boolean cleaningEnabled = false;

    @Column(name = "cleaning_interval_minutes", nullable = false)
    private int cleaningIntervalMinutes = 120;

    @Column(name = "cleaning_checklist_json", length = 1_000_000)
    private String cleaningChecklistJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public LocalTime getDefaultOpenTime() { return defaultOpenTime; }
    public void setDefaultOpenTime(LocalTime defaultOpenTime) { this.defaultOpenTime = defaultOpenTime; }
    public LocalTime getDefaultCloseTime() { return defaultCloseTime; }
    public void setDefaultCloseTime(LocalTime defaultCloseTime) { this.defaultCloseTime = defaultCloseTime; }
    public boolean isCleaningEnabled() { return cleaningEnabled; }
    public void setCleaningEnabled(boolean cleaningEnabled) { this.cleaningEnabled = cleaningEnabled; }
    public int getCleaningIntervalMinutes() { return cleaningIntervalMinutes; }
    public void setCleaningIntervalMinutes(int cleaningIntervalMinutes) { this.cleaningIntervalMinutes = cleaningIntervalMinutes; }
    public String getCleaningChecklistJson() { return cleaningChecklistJson; }
    public void setCleaningChecklistJson(String cleaningChecklistJson) { this.cleaningChecklistJson = cleaningChecklistJson; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
