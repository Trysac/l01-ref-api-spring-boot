package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A domain event written in the transaction of the change (transactional outbox). Fan-out to
 * the matching subscriptions happens in the same transaction, so {@code processed_at} is set
 * on insert; the row remains as the commit-ordered event log.
 */
@Entity
@Table(name = "outbox")
public class OutboxEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(name = "event_type", nullable = false)
    private String eventType;
    @Column(name = "resource_type", nullable = false)
    private String resourceType;
    @Column(name = "resource_id", nullable = false)
    private UUID resourceId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String payload;
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
    @Column(name = "available_at", nullable = false)
    private Instant availableAt;
    @Column(nullable = false)
    private int attempts;
    @Column(name = "processed_at")
    private Instant processedAt;

    protected OutboxEntity() {
    }

    /**
     * @param id           envelope id
     * @param orgId        organization
     * @param eventType    event type
     * @param resourceType booking or event
     * @param resourceId   resource id
     * @param payload      envelope JSON
     * @param occurredAt   business instant
     * @param realNow      real clock (available and processed)
     */
    public OutboxEntity(UUID id, UUID orgId, String eventType, String resourceType, UUID resourceId, String payload,
                        Instant occurredAt, Instant realNow) {
        super(id);
        this.orgId = orgId;
        this.eventType = eventType;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.payload = payload;
        this.occurredAt = occurredAt;
        this.availableAt = realNow;
        this.processedAt = realNow;
    }

    public String getEventType() {
        return eventType;
    }

    public UUID getResourceId() {
        return resourceId;
    }

    public String getPayload() {
        return payload;
    }
}
