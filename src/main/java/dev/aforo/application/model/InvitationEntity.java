package dev.aforo.application.model;

import dev.aforo.domain.InvitationStatus;
import dev.aforo.domain.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * An invitation to join an organization (RN-15), keyed by organization and lower-case email.
 * It holds no user id: the request that creates it never looks the account up.
 */
@Entity
@Table(name = "invitations")
public class InvitationEntity extends AssignedIdEntity {

    /** Lifetime of an invitation on the business clock. */
    public static final Duration TTL = Duration.ofDays(7);

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(nullable = false)
    private String email;
    @Convert(converter = WireConverters.RoleConverter.class)
    @Column(nullable = false)
    private Role role;
    @Convert(converter = WireConverters.InvitationStatusConverter.class)
    @Column(nullable = false)
    private InvitationStatus status;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected InvitationEntity() {
    }

    /**
     * A new {@code pending} invitation that expires {@link #TTL} after {@code createdAt}.
     *
     * @param id        id
     * @param orgId     organization
     * @param email     lower-case email
     * @param role      invited role
     * @param createdAt creation instant (business clock)
     */
    public InvitationEntity(UUID id, UUID orgId, String email, Role role, Instant createdAt) {
        super(id);
        this.orgId = orgId;
        this.email = email;
        this.role = role;
        this.status = InvitationStatus.PENDING;
        this.createdAt = createdAt;
        this.expiresAt = createdAt.plus(TTL);
    }

    /**
     * @param now business clock
     * @return the wire status
     */
    public String wireStatus(Instant now) {
        return status.wire(expiresAt, now);
    }

    /** Marks it revoked. */
    public void revoke() {
        this.status = InvitationStatus.REVOKED;
    }

    /** Marks it accepted. */
    public void accept() {
        this.status = InvitationStatus.ACCEPTED;
    }

    public UUID getOrgId() {
        return orgId;
    }

    public String getEmail() {
        return email;
    }

    public Role getRole() {
        return role;
    }

    public InvitationStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
