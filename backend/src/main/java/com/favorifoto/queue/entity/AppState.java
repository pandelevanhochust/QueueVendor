package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Single-row table holding the shared queue board (rooms/options with their slots). */
@Entity
@Table(name = "app_state")
public class AppState {
    public static final long ID = 1L;

    @Id
    private Long id = ID;

    /** JSON array of {room,label,slots}. Null until the first save (frontend then uses its seed data). */
    @Column(name = "options_json", length = 1000000)
    private String optionsJson;

    @Column(name = "next_guest", nullable = false)
    private int nextGuest = 21;

    @Column(name = "checked_in_json", length = 1000000)
    private String checkedInJson = "[\"Mia Lê\"]";

    @Column(name = "active_guest_json", length = 1000000)
    private String activeGuestJson;

    /** Bumped on every board change (see V4). */
    @Column(nullable = false)
    private long revision;

    public Long getId() { return id; }
    public long getRevision() { return revision; }
    public void bump() { this.revision++; }
    public String getOptionsJson() { return optionsJson; }
    public void setOptionsJson(String v) { this.optionsJson = v; }
    public int getNextGuest() { return nextGuest; }
    public void setNextGuest(int v) { this.nextGuest = v; }
    public String getCheckedInJson() { return checkedInJson; }
    public void setCheckedInJson(String v) { this.checkedInJson = v; }
    public String getActiveGuestJson() { return activeGuestJson; }
    public void setActiveGuestJson(String v) { this.activeGuestJson = v; }
}
