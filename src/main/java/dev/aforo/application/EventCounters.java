package dev.aforo.application;

import dev.aforo.application.port.BookingRepository;
import dev.aforo.application.view.Views.Counters;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Computes the derived {@code seatsTaken} and {@code waitlistTaken} of events (spec §1). */
@Component
public class EventCounters {

    private final BookingRepository bookings;

    EventCounters(BookingRepository bookings) {
        this.bookings = bookings;
    }

    /**
     * @param eventId event
     * @return its counters
     */
    public Counters of(UUID eventId) {
        return of(List.of(eventId)).getOrDefault(eventId, Counters.NONE);
    }

    /**
     * @param eventIds events
     * @return counters by event (events without bookings are absent)
     */
    public Map<UUID, Counters> of(Collection<UUID> eventIds) {
        Map<UUID, Counters> result = new HashMap<>();
        if (eventIds.isEmpty()) {
            return result;
        }
        for (Object[] row : bookings.counters(eventIds)) {
            result.put((UUID) row[0], new Counters(((Number) row[1]).intValue(), ((Number) row[2]).intValue()));
        }
        return result;
    }
}
