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
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
