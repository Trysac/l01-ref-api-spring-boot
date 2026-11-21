package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One audited mutation (RN-12). The representations and the RFC 6902 patch are stored as JSON
 * ({@code jsonb} on PostgreSQL, {@code json} on H2).
 */
@Entity
@Table(name = "audit_entries")
public class AuditEntryEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(nullable = false)
    private Instant at;
    @Column(name = "actor_id")
    private UUID actorId;
    @Column(nullable = false)
    private String action;
    @Column(name = "resource_type", nullable = false)
    private String resourceType;
    @Column(name = "resource_id", nullable = false)
    private UUID resourceId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_state")
    private String before;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_state")
    private String after;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String patch;
    @Column(name = "trace_id", nullable = false)
    private String traceId;

    protected AuditEntryEntity() {
    }

    /**
     * @param id           id
     * @param orgId        organization
     * @param at           business instant
     * @param actorId      actor, null for system actions
     * @param action       {@code <resourceType>.<verb>}
     * @param resourceType resource type
     * @param resourceId   resource id
     * @param before       previous representation (JSON) or null
     * @param after        new representation (JSON) or null
     * @param patch        RFC 6902 patch (JSON array)
     * @param traceId      W3C trace id
     */
    public AuditEntryEntity(UUID id, UUID orgId, Instant at, UUID actorId, String action, String resourceType,
                            UUID resourceId, String before, String after, String patch, String traceId) {
        super(id);
        this.orgId = orgId;
        this.at = at;
        this.actorId = actorId;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.before = before;
        this.after = after;
        this.patch = patch;
        this.traceId = traceId;
    }

    public UUID getOrgId() {
        return orgId;
    }

    public Instant getAt() {
        return at;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getAction() {
        return action;
    }

    public String getResourceType() {
        return resourceType;
    }

    public UUID getResourceId() {
        return resourceId;
    }

    public String getBefore() {
        return before;
    }

    public String getAfter() {
        return after;
    }

    public String getPatch() {
        return patch;
    }

    public String getTraceId() {
        return traceId;
    }
}
