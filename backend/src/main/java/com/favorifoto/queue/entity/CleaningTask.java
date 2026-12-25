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

@Entity
@Table(name = "cleaning_task")
public class CleaningTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "studio_id", nullable = false)
    private Long studioId;

    @Column(name = "operating_day_id", nullable = false)
    private Long operatingDayId;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Column(name = "snoozed_until")
    private Instant snoozedUntil;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CleaningTaskStatus status;

    @Column(name = "checklist_snapshot_json", length = 1_000_000)
    private String checklistSnapshotJson;

    @Column(name = "completed_by_id")
    private Long completedById;

    @Column(name = "completed_at")
    private Instant completedAt;

    public Long getId() { return id; }
    public Long getStudioId() { return studioId; }
    public void setStudioId(Long studioId) { this.studioId = studioId; }
    public Long getOperatingDayId() { return operatingDayId; }
    public void setOperatingDayId(Long operatingDayId) { this.operatingDayId = operatingDayId; }
    public Instant getDueAt() { return dueAt; }
    public void setDueAt(Instant dueAt) { this.dueAt = dueAt; }
    public Instant getSnoozedUntil() { return snoozedUntil; }
    public void setSnoozedUntil(Instant snoozedUntil) { this.snoozedUntil = snoozedUntil; }
    public CleaningTaskStatus getStatus() { return status; }
    public void setStatus(CleaningTaskStatus status) { this.status = status; }
    public String getChecklistSnapshotJson() { return checklistSnapshotJson; }
    public void setChecklistSnapshotJson(String checklistSnapshotJson) { this.checklistSnapshotJson = checklistSnapshotJson; }
    public Long getCompletedById() { return completedById; }
    public void setCompletedById(Long completedById) { this.completedById = completedById; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
}
