package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "room")
public class Room {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "studio_id", nullable = false)
    private Long studioId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 500)
    private String description = "";

    @Column(name = "backdrop_theme", nullable = false, length = 200)
    private String backdropTheme = "";

    @Column(name = "default_duration_minutes", nullable = false)
    private int defaultDurationMinutes = 10;

    /** False = flexible length driven by SessionDurationPolicy; true = always defaultDurationMinutes per shoot. */
    @Column(name = "fixed_duration", nullable = false)
    private boolean fixedDuration = false;

    @Column(name = "changeover_minutes", nullable = false)
    private int changeoverMinutes = 2;

    @Column(name = "max_fixed_per_hour", nullable = false)
    private int maxFixedPerHour = 2;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "display_order", nullable = false)
    private int displayOrder = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public Long getStudioId() { return studioId; }
    public void setStudioId(Long studioId) { this.studioId = studioId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getBackdropTheme() { return backdropTheme; }
    public void setBackdropTheme(String backdropTheme) { this.backdropTheme = backdropTheme; }
    public int getDefaultDurationMinutes() { return defaultDurationMinutes; }
    public void setDefaultDurationMinutes(int defaultDurationMinutes) { this.defaultDurationMinutes = defaultDurationMinutes; }
    public boolean isFixedDuration() { return fixedDuration; }
    public void setFixedDuration(boolean fixedDuration) { this.fixedDuration = fixedDuration; }
    public int getChangeoverMinutes() { return changeoverMinutes; }
    public void setChangeoverMinutes(int changeoverMinutes) { this.changeoverMinutes = changeoverMinutes; }
    public int getMaxFixedPerHour() { return maxFixedPerHour; }
    public void setMaxFixedPerHour(int maxFixedPerHour) { this.maxFixedPerHour = maxFixedPerHour; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public int getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(int displayOrder) { this.displayOrder = displayOrder; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
