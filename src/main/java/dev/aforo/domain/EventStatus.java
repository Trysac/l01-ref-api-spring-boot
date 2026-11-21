package dev.aforo.domain;

import java.util.Optional;

/** Event status. {@link #FINISHED} is never stored: it is derived on read (spec §1). */
public enum EventStatus {
    DRAFT("draft"),
    PUBLISHED("published"),
    CANCELLED("cancelled"),
    FINISHED("finished");

    private final String wire;

    EventStatus(String wire) {
        this.wire = wire;
    }

    /** @return the wire value */
    public String wire() {
        return wire;
    }

    /**
     * Parses a wire value.
     *
     * @param value wire value
     * @return the status, empty when unknown
     */
    public static Optional<EventStatus> fromWire(String value) {
        for (EventStatus status : values()) {
            if (status.wire.equals(value)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }
}
