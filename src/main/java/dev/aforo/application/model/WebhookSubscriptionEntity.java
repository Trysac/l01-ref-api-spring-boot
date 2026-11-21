package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** An outbound webhook subscription; the signing secret is stored encrypted (spec §3.6). */
@Entity
@Table(name = "webhook_subscriptions")
public class WebhookSubscriptionEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(nullable = false)
    private String url;
    @Column(nullable = false)
    private String events;
    private String description;
    @Column(name = "secret_ciphertext", nullable = false)
    private String secretCiphertext;
    @Column(nullable = false)
    private boolean active;
    @Column(nullable = false)
    private int version;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookSubscriptionEntity() {
    }

    /**
     * @param id               id
     * @param orgId            organization
     * @param url              target URL
     * @param events           subscribed event types
     * @param description      description or null
     * @param secretCiphertext encrypted signing secret
     * @param createdAt        creation instant
     */
    public WebhookSubscriptionEntity(UUID id, UUID orgId, String url, List<String> events, String description,
                                     String secretCiphertext, Instant createdAt) {
        super(id);
        this.orgId = orgId;
        this.url = url;
        this.events = String.join(",", events);
        this.description = description;
        this.secretCiphertext = secretCiphertext;
        this.active = true;
        this.version = 1;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /** @return subscribed event types */
    public List<String> eventTypes() {
        return events.isEmpty() ? List.of() : Arrays.asList(events.split(","));
    }

    /**
     * @param type event type
     * @return true when subscribed to it
     */
    public boolean subscribes(String type) {
        return eventTypes().contains(type);
    }

    public UUID getOrgId() {
        return orgId;
    }

    public String getUrl() {
        return url;
    }

    public String getDescription() {
        return description;
    }

    public String getSecretCiphertext() {
        return secretCiphertext;
    }

    public boolean isActive() {
        return active;
    }

    public int getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
