package dev.aforo.application.model;

import dev.aforo.domain.EventRules;
import dev.aforo.domain.EventStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A time slot with a seat capacity. The row is the lock target of every booking change
 * ({@code SELECT ... FOR UPDATE}); {@code version} feeds the ETag of the editable state only.
 */
@Entity
@Table(name = "events")
public class EventEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(name = "venue_id", nullable = false)
    private UUID venueId;
    @Column(nullable = false)
    private String title;
    private String description;
    @Column(name = "starts_at", nullable = false)
    private Instant start;
    @Column(name = "ends_at", nullable = false)
    private Instant end;
    @Column(nullable = false)
    private int capacity;
    @Column(name = "waitlist_enabled", nullable = false)
    private boolean waitlistEnabled;
    @Column(name = "cancellation_window_minutes", nullable = false)
    private int cancellationWindowMinutes;
    @Convert(converter = WireConverters.EventStatusConverter.class)
    @Column(nullable = false)
    private EventStatus status;
    @Column(nullable = false)
    private int version;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected EventEntity() {
    }

    /**
     * Creates a draft event.
     *
     * @param id        id
     * @param orgId     organization
     * @param venueId   venue
     * @param details   editable fields
     * @param createdAt creation instant
     */
    public EventEntity(UUID id, UUID orgId, UUID venueId, Details details, Instant createdAt) {
        super(id);
        this.orgId = orgId;
        this.venueId = venueId;
        this.status = EventStatus.DRAFT;
        this.version = 1;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
        assign(details);
    }

    /**
     * The editable fields of an event.
     *
     * @param title                     title
     * @param description               description or null
     * @param start                     start
     * @param end                       end
     * @param capacity                  capacity
     * @param waitlistEnabled           waitlist flag
     * @param cancellationWindowMinutes member cancellation window
     */
    public record Details(String title, String description, Instant start, Instant end, int capacity,
                          boolean waitlistEnabled, int cancellationWindowMinutes) {
    }

    /** @return the current editable fields */
    public Details details() {
        return new Details(title, description, start, end, capacity, waitlistEnabled, cancellationWindowMinutes);
    }

    /**
     * Applies new editable fields, bumping the version when something changed.
     *
     * @param next new fields
     * @param now  business clock
     * @return true when a field changed
     */
    public boolean update(Details next, Instant now) {
        if (next.equals(details())) {
            return false;
        }
        assign(next);
        bump(now);
        return true;
    }

    /**
     * Moves the stored status and bumps the version (publish, cancel).
     *
     * @param next new stored status
     * @param now  business clock
     */
    public void transition(EventStatus next, Instant now) {
        this.status = next;
        bump(now);
    }

    /**
     * @param now business clock
     * @return the wire status (derives {@code finished})
     */
    public EventStatus wireStatus(Instant now) {
        return EventRules.wireStatus(status, end, now);
    }

    private void assign(Details d) {
        this.title = d.title();
        this.description = d.description();
        this.start = d.start();
        this.end = d.end();
        this.capacity = d.capacity();
        this.waitlistEnabled = d.waitlistEnabled();
        this.cancellationWindowMinutes = d.cancellationWindowMinutes();
    }

    private void bump(Instant now) {
        this.version++;
        this.updatedAt = now;
    }

    public UUID getOrgId() {
        return orgId;
    }

    public UUID getVenueId() {
        return venueId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public Instant getStart() {
        return start;
    }

    public Instant getEnd() {
        return end;
    }

    public int getCapacity() {
        return capacity;
    }

    public boolean isWaitlistEnabled() {
        return waitlistEnabled;
    }

    public int getCancellationWindowMinutes() {
        return cancellationWindowMinutes;
    }

    /** @return the stored status (never {@code finished}) */
    public EventStatus getStatus() {
        return status;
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
