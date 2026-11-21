package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A tenant. */
@Entity
@Table(name = "organizations")
public class OrganizationEntity extends AssignedIdEntity {

    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String slug;
    @Column(nullable = false)
    private String locale;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected OrganizationEntity() {
    }

    /**
     * @param id        id
     * @param name      name
     * @param slug      unique slug
     * @param locale    es or en
     * @param createdAt creation instant
     */
    public OrganizationEntity(UUID id, String name, String slug, String locale, Instant createdAt) {
        super(id);
        this.name = name;
        this.slug = slug;
        this.locale = locale;
        this.createdAt = createdAt;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getLocale() {
        return locale;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
