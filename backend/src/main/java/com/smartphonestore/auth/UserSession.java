package com.smartphonestore.auth;

import com.smartphonestore.user.User;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_sessions")
public class UserSession {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "access_token_hash", nullable = false, unique = true, length = 64)
    private String accessTokenHash;

    @Column(name = "refresh_token_hash", nullable = false, unique = true, length = 64)
    private String refreshTokenHash;

    @Column(name = "access_expires_at", nullable = false)
    private Instant accessExpiresAt;

    @Column(name = "refresh_expires_at", nullable = false)
    private Instant refreshExpiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "device_name", length = 200)
    private String deviceName;

    @Column(name = "ip_address", length = 80)
    private String ipAddress;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserSession() {}

    public UserSession(User user, String accessTokenHash, String refreshTokenHash,
                       Instant accessExpiresAt, Instant refreshExpiresAt,
                       String deviceName, String ipAddress) {
        this.id = UUID.randomUUID();
        this.user = user;
        this.accessTokenHash = accessTokenHash;
        this.refreshTokenHash = refreshTokenHash;
        this.accessExpiresAt = accessExpiresAt;
        this.refreshExpiresAt = refreshExpiresAt;
        this.deviceName = deviceName;
        this.ipAddress = ipAddress;
        this.createdAt = Instant.now();
        this.lastSeenAt = this.createdAt;
    }

    public UUID getId() { return id; }
    public User getUser() { return user; }
    public String getAccessTokenHash() { return accessTokenHash; }
    public String getRefreshTokenHash() { return refreshTokenHash; }
    public Instant getAccessExpiresAt() { return accessExpiresAt; }
    public Instant getRefreshExpiresAt() { return refreshExpiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getDeviceName() { return deviceName; }
    public String getIpAddress() { return ipAddress; }

    public boolean isAccessValid(Instant now) {
        return revokedAt == null && accessExpiresAt.isAfter(now) && user.isActive();
    }

    public boolean isRefreshValid(Instant now) {
        return revokedAt == null && refreshExpiresAt.isAfter(now) && user.isActive();
    }

    public void rotateTokens(String accessTokenHash, String refreshTokenHash,
                             Instant accessExpiresAt, Instant refreshExpiresAt) {
        this.accessTokenHash = accessTokenHash;
        this.refreshTokenHash = refreshTokenHash;
        this.accessExpiresAt = accessExpiresAt;
        this.refreshExpiresAt = refreshExpiresAt;
        this.lastSeenAt = Instant.now();
    }

    public void markSeen() {
        this.lastSeenAt = Instant.now();
    }

    public void revoke() {
        this.revokedAt = Instant.now();
    }
}
