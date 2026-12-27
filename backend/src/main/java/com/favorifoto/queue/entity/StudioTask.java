package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalTime;

@Entity
@Table(name = "studio_task")
public class StudioTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "studio_id", nullable = false)
    private Long studioId;

    @Column(name = "operating_day_id", nullable = false)
    private Long operatingDayId;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(name = "tag_id")
    private Long tagId;

    @Column(name = "assigned_account_id")
    private Long assignedAccountId;

    @Column(name = "assigned_display_name", length = 120)
    private String assignedDisplayName;

    @Column(name = "due_time")
    private LocalTime dueTime;

    @Column(name = "reminder_enabled", nullable = false)
    private boolean reminderEnabled = false;

    @Column(name = "reminder_interval_minutes")
    private Integer reminderIntervalMinutes;

    @Column(name = "next_remind_at")
    private Instant nextRemindAt;

    @Column(name = "snoozed_until")
    private Instant snoozedUntil;

    @Column(name = "checklist_json", nullable = false, length = 1_000_000)
    private String checklistJson = "[]";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StudioTaskStatus status = StudioTaskStatus.OPEN;

    @Column(name = "created_by_id")
    private Long createdById;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public Long getStudioId() { return studioId; }
    public void setStudioId(Long studioId) { this.studioId = studioId; }
    public Long getOperatingDayId() { return operatingDayId; }
    public void setOperatingDayId(Long operatingDayId) { this.operatingDayId = operatingDayId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Long getTagId() { return tagId; }
    public void setTagId(Long tagId) { this.tagId = tagId; }
    public Long getAssignedAccountId() { return assignedAccountId; }
    public void setAssignedAccountId(Long assignedAccountId) { this.assignedAccountId = assignedAccountId; }
    public String getAssignedDisplayName() { return assignedDisplayName; }
    public void setAssignedDisplayName(String assignedDisplayName) { this.assignedDisplayName = assignedDisplayName; }
    public LocalTime getDueTime() { return dueTime; }
    public void setDueTime(LocalTime dueTime) { this.dueTime = dueTime; }
    public boolean isReminderEnabled() { return reminderEnabled; }
    public void setReminderEnabled(boolean reminderEnabled) { this.reminderEnabled = reminderEnabled; }
    public Integer getReminderIntervalMinutes() { return reminderIntervalMinutes; }
    public void setReminderIntervalMinutes(Integer reminderIntervalMinutes) { this.reminderIntervalMinutes = reminderIntervalMinutes; }
    public Instant getNextRemindAt() { return nextRemindAt; }
    public void setNextRemindAt(Instant nextRemindAt) { this.nextRemindAt = nextRemindAt; }
    public Instant getSnoozedUntil() { return snoozedUntil; }
    public void setSnoozedUntil(Instant snoozedUntil) { this.snoozedUntil = snoozedUntil; }
    public String getChecklistJson() { return checklistJson; }
    public void setChecklistJson(String checklistJson) { this.checklistJson = checklistJson; }
    public StudioTaskStatus getStatus() { return status; }
    public void setStatus(StudioTaskStatus status) { this.status = status; }
    public Long getCreatedById() { return createdById; }
    public void setCreatedById(Long createdById) { this.createdById = createdById; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
