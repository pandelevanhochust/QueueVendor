package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "studio_task_completion")
public class StudioTaskCompletion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "studio_id", nullable = false)
    private Long studioId;

    @Column(name = "operating_day_id", nullable = false)
    private Long operatingDayId;

    @Column(name = "task_id")
    private Long taskId;

    @Column(name = "task_title", nullable = false, length = 160)
    private String taskTitle;

    @Column(name = "tag_name", length = 60)
    private String tagName;

    @Column(name = "tag_color", length = 16)
    private String tagColor;

    @Column(name = "checklist_snapshot_json", length = 1_000_000)
    private String checklistSnapshotJson;

    @Column(name = "completed_by_id")
    private Long completedById;

    @Column(name = "completed_by_name", length = 120)
    private String completedByName;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    public Long getId() { return id; }
    public Long getStudioId() { return studioId; }
    public void setStudioId(Long studioId) { this.studioId = studioId; }
    public Long getOperatingDayId() { return operatingDayId; }
    public void setOperatingDayId(Long operatingDayId) { this.operatingDayId = operatingDayId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getTaskTitle() { return taskTitle; }
    public void setTaskTitle(String taskTitle) { this.taskTitle = taskTitle; }
    public String getTagName() { return tagName; }
    public void setTagName(String tagName) { this.tagName = tagName; }
    public String getTagColor() { return tagColor; }
    public void setTagColor(String tagColor) { this.tagColor = tagColor; }
    public String getChecklistSnapshotJson() { return checklistSnapshotJson; }
    public void setChecklistSnapshotJson(String checklistSnapshotJson) { this.checklistSnapshotJson = checklistSnapshotJson; }
    public Long getCompletedById() { return completedById; }
    public void setCompletedById(Long completedById) { this.completedById = completedById; }
    public String getCompletedByName() { return completedByName; }
    public void setCompletedByName(String completedByName) { this.completedByName = completedByName; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
}
