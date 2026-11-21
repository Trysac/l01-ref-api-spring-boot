package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A place with an IANA time zone; versioned (ETag). */
@Entity
@Table(name = "venues")
public class VenueEntity extends AssignedIdEntity {

    @Column(name = "org_id", nullable = false)
    private UUID orgId;
    @Column(nullable = false)
    private String name;
    private String address;
    @Column(nullable = false)
    private String timezone;
    @Column(nullable = false)
    private int version;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected VenueEntity() {
    }

    /**
     * @param id        id
     * @param orgId     organization
     * @param name      name
     * @param address   address or null
     * @param timezone  IANA zone
     * @param createdAt creation instant
     */
    public VenueEntity(UUID id, UUID orgId, String name, String address, String timezone, Instant createdAt) {
        super(id);
        this.orgId = orgId;
        this.name = name;
        this.address = address;
        this.timezone = timezone;
        this.version = 1;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /**
     * Applies a partial update and bumps the version when something changed.
     *
     * @param newName     new name
     * @param newAddress  new address
     * @param newTimezone new zone
     * @param now         business clock
     * @return true when a field changed
     */
    public boolean update(String newName, String newAddress, String newTimezone, Instant now) {
        boolean changed = !name.equals(newName) || !Objects.equals(address, newAddress)
                || !timezone.equals(newTimezone);
        if (changed) {
            this.name = newName;
            this.address = newAddress;
            this.timezone = newTimezone;
            this.version++;
            this.updatedAt = now;
        }
        return changed;
    }

    public UUID getOrgId() {
        return orgId;
    }

    public String getName() {
        return name;
    }

    public String getAddress() {
        return address;
    }

    public String getTimezone() {
        return timezone;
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
