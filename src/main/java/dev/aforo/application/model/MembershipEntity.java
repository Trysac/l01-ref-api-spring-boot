package dev.aforo.application.model;

import dev.aforo.domain.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** The role of a user in an organization; versioned (ETag). */
@Entity
@Table(name = "memberships")
public class MembershipEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Convert(converter = WireConverters.RoleConverter.class)
    @Column(nullable = false)
    private Role role;
    @Column(nullable = false)
    private int version;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MembershipEntity() {
    }

    /**
     * @param id        id
     * @param orgId     organization
     * @param userId    user
     * @param role      role
     * @param createdAt creation instant
     */
    public MembershipEntity(UUID id, UUID orgId, UUID userId, Role role, Instant createdAt) {
        super(id);
        this.orgId = orgId;
        this.userId = userId;
        this.role = role;
        this.version = 1;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /**
     * Changes the role and bumps the version.
     *
     * @param newRole new role
     * @param now     business clock
     */
    public void changeRole(Role newRole, Instant now) {
        this.role = newRole;
        this.version++;
        this.updatedAt = now;
    }

    public UUID getOrgId() {
        return orgId;
    }

    public UUID getUserId() {
        return userId;
    }

    public Role getRole() {
        return role;
    }

    public int getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
