package dev.aforo.application;

import dev.aforo.application.model.EventEntity;
import dev.aforo.application.port.EventHooks;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Placeholder of {@link EventHooks} until the booking module (part B) exists. Part B replaces
 * this class with the RN-06 promotion on capacity raise, the RN-10 cascade on cancellation and
 * the {@code event.updated} / {@code event.cancelled} outbox entries.
 */
@Component
class PendingBookingEventHooks implements EventHooks {

    @Override
    public void afterUpdate(EventEntity event, int previousCapacity, String traceId) {
        // Part B: promote waitlisted bookings when the capacity grew; emit event.updated.
    }

    @Override
    public void afterCancel(EventEntity event, UUID actorId, String traceId) {
        // Part B: cancel confirmed and waitlisted bookings, audit and emit booking.cancelled, then event.cancelled.
    }
}
