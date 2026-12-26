package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Persistent, 1-to-1 reusable QR Link tied to a single Booking and Studio (ADR-0001 & ADR-0002).
 * Expires 3 hours after the Booking's final Session end.
 */
@Entity
@Table(name = "qr_link")
public class QrLink {
    @Id
    @Column(length = 64)
    private String token;

    @Column(name = "booking_id", nullable = false, unique = true)
    private Long bookingId;

    @Column(name = "studio_id", nullable = false)
    private Long studioId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "profile_name", length = 120)
    private String profileName;

    @Column(name = "first_visit")
    private Boolean firstVisit;

    @Column(length = 100)
    private String source;

    @Column(length = 100)
    private String social;

    @Column(length = 16)
    private String rating;

    @Column(length = 1000)
    private String feedback;

    @Column(name = "feedback_submitted", nullable = false)
    private boolean feedbackSubmitted = false;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public Long getBookingId() { return bookingId; }
    public void setBookingId(Long bookingId) { this.bookingId = bookingId; }
    public Long getStudioId() { return studioId; }
    public void setStudioId(Long studioId) { this.studioId = studioId; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public String getProfileName() { return profileName; }
    public void setProfileName(String profileName) { this.profileName = profileName; }
    public Boolean getFirstVisit() { return firstVisit; }
    public void setFirstVisit(Boolean firstVisit) { this.firstVisit = firstVisit; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getSocial() { return social; }
    public void setSocial(String social) { this.social = social; }
    public String getRating() { return rating; }
    public void setRating(String rating) { this.rating = rating; }
    public String getFeedback() { return feedback; }
    public void setFeedback(String feedback) { this.feedback = feedback; }
    public boolean isFeedbackSubmitted() { return feedbackSubmitted; }
    public void setFeedbackSubmitted(boolean feedbackSubmitted) { this.feedbackSubmitted = feedbackSubmitted; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
