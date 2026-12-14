package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "attendance")
public class Attendance {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;
    @Column(nullable = false, length = 8)
    private String action;
    /** Client-formatted local time string (vi-VN, GMT+7), kept verbatim for display. */
    @Column(name = "at_text")
    private String atText;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String v) { this.name = v; }
    public String getAction() { return action; }
    public void setAction(String v) { this.action = v; }
    public String getAtText() { return atText; }
    public void setAtText(String v) { this.atText = v; }
    public Instant getCreatedAt() { return createdAt; }
}
