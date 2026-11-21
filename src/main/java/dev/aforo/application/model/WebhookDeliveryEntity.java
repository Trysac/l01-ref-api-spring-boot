package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One notification to one subscription and its attempts. Rows are written in the transaction of
 * the change (transactional outbox) and sent by the in-process dispatcher. The wire times
 * {@code lastAttemptAt} and {@code nextAttemptAt} use the business clock (spec §3.8, 1.1 #17);
 * only {@code dueAt}, when the dispatcher actually runs the attempt, uses the real clock.
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDeliveryEntity extends AssignedIdEntity {

    /** Back-off before automatic retry n (1-based), in minutes: 1, 2, 4, 8, 16, 32. */
    public static final int[] BACKOFF_MINUTES = {1, 2, 4, 8, 16, 32};
    /** Automatic attempts in total: the first one plus six retries. */
    public static final int MAX_AUTO_ATTEMPTS = 7;

    @Column(name = "webhook_id", nullable = false)
    private UUID webhookId;
    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(name = "outbox_id")
    private UUID outboxId;
    @Column(name = "event_type", nullable = false)
    private String eventType;
    @Column(name = "payload_id", nullable = false)
    private UUID payloadId;
    @Column(name = "resource_id", nullable = false)
    private UUID resourceId;
    @Column(nullable = false)
    private String payload;
    @Column(nullable = false)
    private String status;
    @Column(nullable = false)
    private int attempts;
    @Column(name = "auto_attempts", nullable = false)
    private int autoAttempts;
    @Column(name = "response_status")
    private Integer responseStatus;
    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;
    @Column(name = "due_at")
    private Instant dueAt;
    @Column(name = "locked_until")
    private Instant lockedUntil;
    @Column(name = "redeliver_requested", nullable = false)
    private boolean redeliverRequested;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "trace_id")
    private String traceId;

    protected WebhookDeliveryEntity() {
    }

    /**
     * A pending delivery due now.
     *
     * @param id         id
     * @param webhookId  subscription
     * @param orgId      organization
     * @param outboxId   outbox entry
     * @param eventType  event type
     * @param payloadId  envelope id
     * @param resourceId booking or event id (ordering key)
     * @param payload    envelope JSON
     * @param createdAt  business creation instant
     * @param dueAt      real-clock instant of the first attempt
     * @param traceId    W3C trace id of the change (propagated as traceparent), or null
     */
    public WebhookDeliveryEntity(UUID id, UUID webhookId, UUID orgId, UUID outboxId, String eventType, UUID payloadId,
                                 UUID resourceId, String payload, Instant createdAt, Instant dueAt,
                                 String traceId) {
        super(id);
        this.webhookId = webhookId;
        this.orgId = orgId;
        this.outboxId = outboxId;
        this.eventType = eventType;
        this.payloadId = payloadId;
        this.resourceId = resourceId;
        this.payload = payload;
        this.status = "pending";
        this.createdAt = createdAt;
        this.nextAttemptAt = createdAt;
        this.dueAt = dueAt;
        this.traceId = traceId;
    }

    /**
     * Queues one immediate manual attempt. While an attempt is in flight the request is kept
     * and served when that attempt completes.
     *
     * @param now      real clock (scheduling and lease)
     * @param business business clock (wire {@code nextAttemptAt})
     */
    public void requestRedelivery(Instant now, Instant business) {
        this.redeliverRequested = true;
        if (lockedUntil == null || !lockedUntil.isAfter(now)) {
            this.status = "pending";
            this.nextAttemptAt = business;
            this.dueAt = now;
        }
    }

    /**
     * Takes the lease of an attempt.
     *
     * @param now   real clock
     * @param lease lease end
     * @return true when the attempt is a manual redelivery
     */
    public boolean claim(Instant now, Instant lease) {
        boolean manual = redeliverRequested;
        this.redeliverRequested = false;
        this.lockedUntil = lease;
        return manual;
    }

    /**
     * Records the outcome of an attempt and schedules the next one, fenced on the lease: a
     * result whose lease was lost (expired and re-claimed) is dropped.
     *
     * @param lease    lease taken by {@link #claim}
     * @param manual   whether the attempt was a redelivery
     * @param ok       2xx answer
     * @param response HTTP status or null when no answer
     * @param now      real clock (schedules the next attempt)
     * @param business business clock (wire {@code lastAttemptAt} and {@code nextAttemptAt})
     * @return false when the lease is no longer held and nothing was recorded
     */
    public boolean complete(Instant lease, boolean manual, boolean ok, Integer response, Instant now,
                            Instant business) {
        if (lockedUntil == null || !lockedUntil.equals(lease)) {
            return false;
        }
        attempts++;
        if (!manual) {
            autoAttempts++;
        }
        responseStatus = response;
        lastAttemptAt = business;
        lockedUntil = null;
        if (ok) {
            status = "succeeded";
            nextAttemptAt = null;
            dueAt = null;
        } else if (autoAttempts >= MAX_AUTO_ATTEMPTS) {
            status = "failed";
            nextAttemptAt = null;
            dueAt = null;
        } else {
            status = "pending";
            int retry = Math.max(1, autoAttempts);
            long backoff = 60L * BACKOFF_MINUTES[Math.min(retry, BACKOFF_MINUTES.length) - 1];
            nextAttemptAt = business.plusSeconds(backoff);
            dueAt = now.plusSeconds(backoff);
        }
        if (redeliverRequested) {
            status = "pending";
            nextAttemptAt = business;
            dueAt = now;
        }
        return true;
    }

    public UUID getWebhookId() {
        return webhookId;
    }

    public UUID getOrgId() {
        return orgId;
    }

    public String getEventType() {
        return eventType;
    }

    public UUID getPayloadId() {
        return payloadId;
    }

    public UUID getResourceId() {
        return resourceId;
    }

    public String getPayload() {
        return payload;
    }

    public String getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getAutoAttempts() {
        return autoAttempts;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public boolean isRedeliverRequested() {
        return redeliverRequested;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getTraceId() {
        return traceId;
    }
}
