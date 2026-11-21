package dev.aforo.domain;

import java.time.Instant;
import java.util.Optional;

/** Stored invitation status (RN-15); {@code expired} exists only on the wire. */
public enum InvitationStatus {
    PENDING("pending"),
    ACCEPTED("accepted"),
    REVOKED("revoked");

    /** Wire value of a {@code pending} invitation whose {@code expiresAt} is not after now. */
    public static final String EXPIRED = "expired";

    private final String wire;

    InvitationStatus(String wire) {
        this.wire = wire;
    }

    /** @return the stored value */
    public String wire() {
        return wire;
    }

    /**
     * @param value stored value
     * @return the status, if known
     */
    public static Optional<InvitationStatus> fromWire(String value) {
        for (InvitationStatus status : values()) {
            if (status.wire.equals(value)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }

    /**
     * @param expiresAt expiry instant
     * @param now       business clock
     * @return the wire status: {@code expired} for a pending invitation with {@code expiresAt <= now}
     */
    public String wire(Instant expiresAt, Instant now) {
        return this == PENDING && !expiresAt.isAfter(now) ? EXPIRED : wire;
    }
}
