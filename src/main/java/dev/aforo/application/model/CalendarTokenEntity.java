package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A revocable iCal feed token; the token itself is HMAC-signed and never stored (RN-13). */
@Entity
@Table(name = "calendar_tokens")
public class CalendarTokenEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(name = "created_by")
    private UUID createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected CalendarTokenEntity() {
    }

    /**
     * @param id        id
     * @param orgId     organization
     * @param createdBy owner who created it
     * @param createdAt creation instant
     */
    public CalendarTokenEntity(UUID id, UUID orgId, UUID createdBy, Instant createdAt) {
        super(id);
        this.orgId = orgId;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    /** @param now revocation instant */
    public void revoke(Instant now) {
        this.revokedAt = now;
    }

    public UUID getOrgId() {
        return orgId;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}
