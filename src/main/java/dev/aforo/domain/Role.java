package dev.aforo.domain;

import java.util.Optional;

/** Membership role inside an organization (spec §3.1 role matrix). */
public enum Role {
    OWNER("owner"),
    STAFF("staff"),
    MEMBER("member");

    private final String wire;

    Role(String wire) {
        this.wire = wire;
    }

    /** @return the value used on the wire and in storage */
    public String wire() {
        return wire;
    }

    /** @return true for staff and owner, the roles that see drafts and every booking */
    public boolean isStaffOrOwner() {
        return this != MEMBER;
    }

    /**
     * Parses a wire value.
     *
     * @param value wire value
     * @return the role, empty when unknown
     */
    public static Optional<Role> fromWire(String value) {
        for (Role role : values()) {
            if (role.wire.equals(value)) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }
}
