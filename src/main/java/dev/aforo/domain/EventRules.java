package dev.aforo.domain;

import java.time.Instant;

/** Pure event rules shared by every use case (spec §1 derived values, RN-01, RN-09). */
public final class EventRules {

    private EventRules() {
    }

    /**
     * Wire status: a stored {@code published} event whose end is not after now is {@code finished}.
     *
     * @param stored stored status (never {@link EventStatus#FINISHED})
     * @param end    event end
     * @param now    business clock
     * @return the status shown on the wire
     */
    public static EventStatus wireStatus(EventStatus stored, Instant end, Instant now) {
        if (stored == EventStatus.PUBLISHED && !end.isAfter(now)) {
            return EventStatus.FINISHED;
        }
        return stored;
    }

    /**
     * Waitlist capacity in seats: {@code ceil(capacity × 0.5)} when enabled, else 0 (RN-03).
     *
     * @param capacity        event capacity
     * @param waitlistEnabled whether the waitlist is enabled
     * @return the waitlist capacity
     */
    public static int waitlistCapacity(int capacity, boolean waitlistEnabled) {
        return waitlistEnabled ? (capacity + 1) / 2 : 0;
    }

    /**
     * RN-09: cancelled and finished events are not editable.
     *
     * @param wire wire status
     * @return true when the event can be patched
     */
    public static boolean isEditable(EventStatus wire) {
        return wire == EventStatus.DRAFT || wire == EventStatus.PUBLISHED;
    }

    /**
     * Only drafts whose start is in the future can be published.
     *
     * @param wire  wire status
     * @param start event start
     * @param now   business clock
     * @return true when publishing is a valid transition
     */
    public static boolean canPublish(EventStatus wire, Instant start, Instant now) {
        return wire == EventStatus.DRAFT && start.isAfter(now);
    }

    /**
     * Only draft and (not finished) published events can be cancelled; the wire status decides.
     *
     * @param wire wire status
     * @return true when cancelling is a valid transition
     */
    public static boolean canCancel(EventStatus wire) {
        return wire == EventStatus.DRAFT || wire == EventStatus.PUBLISHED;
    }

    /**
     * RN-01: only published events whose start is after now accept bookings.
     *
     * @param wire  wire status
     * @param start event start
     * @param now   business clock
     * @return true when the event is bookable
     */
    public static boolean isBookable(EventStatus wire, Instant start, Instant now) {
        return wire == EventStatus.PUBLISHED && start.isAfter(now);
    }
}
