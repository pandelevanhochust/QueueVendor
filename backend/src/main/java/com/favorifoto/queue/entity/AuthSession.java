package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "auth_session")
public class AuthSession {
    @Id
    @Column(name = "token_hash", length = 64)
    private String tokenHash;
    @Column(nullable = false, length = 16)
    private String role;
    @Column(name = "staff_id")
    private Long staffId;
    @Column(name = "staff_name", length = 100)
    private String staffName;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String v) { this.tokenHash = v; }
    public String getRole() { return role; }
    public void setRole(String v) { this.role = v; }
    public Long getStaffId() { return staffId; }
    public void setStaffId(Long v) { this.staffId = v; }
    public String getStaffName() { return staffName; }
    public void setStaffName(String v) { this.staffName = v; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant v) { this.expiresAt = v; }
}
