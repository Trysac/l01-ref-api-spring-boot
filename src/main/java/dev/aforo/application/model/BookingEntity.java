package dev.aforo.application.model;

import dev.aforo.domain.BookingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A seat reservation. State changes are part B; part A reads it for counters and fingerprints. */
@Entity
@Table(name = "bookings")
public class BookingEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(name = "event_id", nullable = false)
    private UUID eventId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(nullable = false)
    private int seats;
    @Convert(converter = WireConverters.BookingStatusConverter.class)
    @Column(nullable = false)
    private BookingStatus status;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Column(name = "cancelled_at")
    private Instant cancelledAt;
    @Column(name = "checked_in_at")
    private Instant checkedInAt;

    protected BookingEntity() {
    }

    /**
     * @param id        id
     * @param orgId     organization
     * @param eventId   event
     * @param userId    user
     * @param seats     1..6
     * @param status    initial status
     * @param createdAt creation instant
     */
    public BookingEntity(UUID id, UUID orgId, UUID eventId, UUID userId, int seats, BookingStatus status,
                         Instant createdAt) {
        super(id);
        this.orgId = orgId;
        this.eventId = eventId;
        this.userId = userId;
        this.seats = seats;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /**
     * Moves the status, stamping cancellation and check-in instants.
     *
     * @param next new status
     * @param now  business clock
     */
    public void transition(BookingStatus next, Instant now) {
        this.status = next;
        this.updatedAt = now;
        if (next == BookingStatus.CANCELLED) {
            this.cancelledAt = now;
        } else if (next == BookingStatus.CHECKED_IN) {
            this.checkedInAt = now;
        }
    }

    public UUID getOrgId() {
        return orgId;
    }

    public UUID getEventId() {
        return eventId;
    }

    public UUID getUserId() {
        return userId;
    }

    public int getSeats() {
        return seats;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public Instant getCheckedInAt() {
        return checkedInAt;
    }
}
