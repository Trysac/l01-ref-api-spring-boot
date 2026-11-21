package dev.aforo.application.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** A user; the email is unique case-insensitively through {@code email_normalized}. */
@Entity
@Table(name = "users")
public class UserEntity extends AssignedIdEntity {

    @Column(nullable = false)
    private String email;
    @Column(name = "email_normalized", nullable = false)
    private String emailNormalized;
    @Column(name = "display_name", nullable = false)
    private String displayName;
    @Column(nullable = false)
    private String locale;
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserEntity() {
    }

    /**
     * @param id           id
     * @param email        email as given
     * @param displayName  display name
     * @param locale       es or en
     * @param passwordHash argon2id hash
     * @param createdAt    creation instant
     */
    public UserEntity(UUID id, String email, String displayName, String locale, String passwordHash, Instant createdAt) {
        super(id);
        this.email = email;
        this.emailNormalized = normalize(email);
        this.displayName = displayName;
        this.locale = locale;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
    }

    /**
     * @param email an email
     * @return the case-insensitive key
     */
    public static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getLocale() {
        return locale;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
