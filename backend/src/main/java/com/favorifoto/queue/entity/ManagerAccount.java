package com.favorifoto.queue.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The single shared manager credential (PBKDF2 hash + salt, hex encoded). */
@Entity
@Table(name = "manager_account")
public class ManagerAccount {
    public static final long ID = 1L;

    @Id
    private Long id = ID;
    @Column(nullable = false)
    private String salt;
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    public Long getId() { return id; }
    public String getSalt() { return salt; }
    public void setSalt(String v) { this.salt = v; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String v) { this.passwordHash = v; }
}
