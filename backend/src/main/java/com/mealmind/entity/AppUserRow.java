package com.mealmind.entity;

import java.time.LocalDateTime;

/**
 * Persistence row for app_user. Never returned by a controller: it carries the password hash. There is deliberately no
 * toString(), so logging a row cannot print the hash.
 */
public class AppUserRow {
    private Long id;
    private String email;                 // trimmed and lower-cased
    private String passwordHash;          // BCrypt; null = this account cannot log in
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
