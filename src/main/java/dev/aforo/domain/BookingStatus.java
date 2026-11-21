package dev.aforo.domain;

import java.util.Optional;

/** Booking status (spec §1). */
public enum BookingStatus {
    CONFIRMED("confirmed"),
    WAITLISTED("waitlisted"),
    CANCELLED("cancelled"),
    CHECKED_IN("checked_in");

    private final String wire;

    BookingStatus(String wire) {
        this.wire = wire;
    }

    /** @return the wire value */
    public String wire() {
        return wire;
    }

    /** @return true when the booking occupies a seat of the event ({@code seatsTaken}) */
    public boolean takesSeat() {
        return this == CONFIRMED || this == CHECKED_IN;
    }

    /**
     * Parses a wire value.
     *
     * @param value wire value
     * @return the status, empty when unknown
     */
    public static Optional<BookingStatus> fromWire(String value) {
        for (BookingStatus status : values()) {
            if (status.wire.equals(value)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }
}
