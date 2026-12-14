package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One QR link per guest ticket, plus the guest's survey answers, rating and feedback. */
@Entity
@Table(name = "guest_link")
public class GuestLink {
    @Id
    @Column(length = 64)
    private String token;

    @Column(name = "guest_number", nullable = false)
    private int guestNumber;
    private String name;
    private String room;
    private String label;
    @Column(name = "slot_time", length = 16)
    private String slotTime;

    @Column(name = "profile_set", nullable = false)
    private boolean profileSet;
    @Column(name = "profile_name")
    private String profileName;
    @Column(name = "first_visit")
    private Boolean firstVisit;
    private String source;
    private String social;

    @Column(length = 16)
    private String rating;
    @Column(length = 1000)
    private String feedback;
    @Column(name = "feedback_submitted", nullable = false)
    private boolean feedbackSubmitted;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public String getToken() { return token; }
    public void setToken(String v) { this.token = v; }
    public int getGuestNumber() { return guestNumber; }
    public void setGuestNumber(int v) { this.guestNumber = v; }
    public String getName() { return name; }
    public void setName(String v) { this.name = v; }
    public String getRoom() { return room; }
    public void setRoom(String v) { this.room = v; }
    public String getLabel() { return label; }
    public void setLabel(String v) { this.label = v; }
    public String getSlotTime() { return slotTime; }
    public void setSlotTime(String v) { this.slotTime = v; }
    public boolean isProfileSet() { return profileSet; }
    public void setProfileSet(boolean v) { this.profileSet = v; }
    public String getProfileName() { return profileName; }
    public void setProfileName(String v) { this.profileName = v; }
    public Boolean getFirstVisit() { return firstVisit; }
    public void setFirstVisit(Boolean v) { this.firstVisit = v; }
    public String getSource() { return source; }
    public void setSource(String v) { this.source = v; }
    public String getSocial() { return social; }
    public void setSocial(String v) { this.social = v; }
    public String getRating() { return rating; }
    public void setRating(String v) { this.rating = v; }
    public String getFeedback() { return feedback; }
    public void setFeedback(String v) { this.feedback = v; }
    public boolean isFeedbackSubmitted() { return feedbackSubmitted; }
    public void setFeedbackSubmitted(boolean v) { this.feedbackSubmitted = v; }
    public Instant getCreatedAt() { return createdAt; }
}
