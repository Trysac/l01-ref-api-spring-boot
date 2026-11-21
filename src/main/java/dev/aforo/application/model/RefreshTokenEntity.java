package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A refresh token, stored as SHA-256; tokens of one login share a family (spec §3.2). */
@Entity
@Table(name = "refresh_tokens")
public class RefreshTokenEntity extends AssignedIdEntity {

    @Column(name = "token_hash", nullable = false)
    private String tokenHash;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "family_id", nullable = false)
    private UUID familyId;
    @Column(name = "parent_id")
    private UUID parentId;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "used_at")
    private Instant usedAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected RefreshTokenEntity() {
    }

    /**
     * @param id        id
     * @param tokenHash SHA-256 hex of the opaque token
     * @param userId    owner
     * @param familyId  family (the login)
     * @param parentId  rotated predecessor, null for the first of a family
     * @param createdAt creation instant
     * @param expiresAt expiry instant
     */
    public RefreshTokenEntity(UUID id, String tokenHash, UUID userId, UUID familyId, UUID parentId,
                              Instant createdAt, Instant expiresAt) {
        super(id);
        this.tokenHash = tokenHash;
        this.userId = userId;
        this.familyId = familyId;
        this.parentId = parentId;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /** @param now marks the token as rotated */
    public void markUsed(Instant now) {
        this.usedAt = now;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public UUID getParentId() {
        return parentId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}
