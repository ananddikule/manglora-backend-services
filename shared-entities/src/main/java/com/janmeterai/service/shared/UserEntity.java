package com.janmeterai.service.shared;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "app_users")
public class UserEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "full_name", nullable = false, length = 160)
    private String fullName;
    @Column(nullable = false, unique = true, length = 64)
    private String username;
    @Column(nullable = false, unique = true, length = 254)
    private String email;
    @Column(nullable = false, unique = true, length = 16)
    private String mobile;
    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private UserRole role;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    public long getAuthVersion() { return authVersion; }
    public void revokeTokens() { authVersion++; }
    public void updateContact(String name, String email, String mobile) {
        this.fullName = name.strip();
        this.email = email.strip().toLowerCase(Locale.ROOT);
        this.mobile = mobile.strip();
    }
    public void changeLogin(String username, String email, String newHash) {
        this.username = username.strip().toLowerCase(Locale.ROOT);
        this.email = email.strip().toLowerCase(Locale.ROOT);
        if (newHash != null) passwordHash = newHash;
        revokeTokens();
    }

    protected UserEntity() {}

    public UserEntity(String fullName, String username, String email, String mobile,
                      String passwordHash, UserRole role) {
        this.fullName = fullName.strip();
        this.username = username.strip().toLowerCase(Locale.ROOT);
        this.email = email.strip().toLowerCase(Locale.ROOT);
        this.mobile = mobile.strip();
        this.passwordHash = passwordHash;
        this.role = role;
    }

    @PrePersist void created() { createdAt = updatedAt = Instant.now(); }
    @PreUpdate void updated() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getFullName() { return fullName; }
    public String getUsername() { return username; }
    public String getEmail() { return email; }
    public String getMobile() { return mobile; }
    public String passwordHash() { return passwordHash; }
    public UserRole getRole() { return role; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { if (this.active != active) revokeTokens(); this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
