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

/** Public marketplace discovery profile for a Studio, moderated by Platform Admins. */
@Entity
@Table(name = "listing")
public class Listing {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "studio_id", nullable = false, unique = true)
    private Long studioId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ListingStatus status = ListingStatus.DRAFT;

    @Column(name = "is_visible", nullable = false)
    private boolean visible = false;

    @Column(nullable = false, length = 160)
    private String tagline = "";

    @Column(nullable = false, length = 240)
    private String address = "";

    @Column(nullable = false, length = 80)
    private String district = "";

    @Column(nullable = false, length = 80)
    private String city = "";

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description = "";

    @Column(name = "cover_image_key", length = 300)
    private String coverImageKey;

    @Column(name = "gallery_json", nullable = false, columnDefinition = "TEXT")
    private String galleryJson = "[]";

    @Column(name = "reviewed_by_id")
    private Long reviewedById;

    @Column(name = "review_note", length = 500)
    private String reviewNote;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Long getId() { return id; }
    public Long getStudioId() { return studioId; }
    public void setStudioId(Long studioId) { this.studioId = studioId; }
    public ListingStatus getStatus() { return status; }
    public void setStatus(ListingStatus status) { this.status = status; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean visible) { this.visible = visible; }
    public String getTagline() { return tagline; }
    public void setTagline(String tagline) { this.tagline = tagline; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCoverImageKey() { return coverImageKey; }
    public void setCoverImageKey(String coverImageKey) { this.coverImageKey = coverImageKey; }
    public String getGalleryJson() { return galleryJson; }
    public void setGalleryJson(String galleryJson) { this.galleryJson = galleryJson; }
    public Long getReviewedById() { return reviewedById; }
    public void setReviewedById(Long reviewedById) { this.reviewedById = reviewedById; }
    public String getReviewNote() { return reviewNote; }
    public void setReviewNote(String reviewNote) { this.reviewNote = reviewNote; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
