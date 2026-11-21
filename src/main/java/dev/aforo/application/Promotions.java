package dev.aforo.application;

import dev.aforo.application.model.BookingEntity;
import dev.aforo.application.model.EventEntity;
import dev.aforo.application.port.BookingRepository;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.view.Views;
import dev.aforo.domain.BookingStatus;
import dev.aforo.domain.EventStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * RN-06: when seats are freed (a confirmed booking cancelled, capacity raised) the waitlist is
 * scanned in FIFO order and every booking that fits is promoted; one that does not fit is
 * skipped. Runs under the event row lock, only while the event is published (wire status).
 * Promotions are audited with a null actor and emit {@code booking.promoted}.
 */
@Component
public class Promotions {

    private final BookingRepository bookings;
    private final EventCounters counters;
    private final BookingQueries queries;
    private final AuditLog audit;
    private final WebhookEvents webhooks;
    private final BusinessClock clock;

    Promotions(BookingRepository bookings, EventCounters counters, BookingQueries queries, AuditLog audit,
               WebhookEvents webhooks, BusinessClock clock) {
        this.bookings = bookings;
        this.counters = counters;
        this.queries = queries;
        this.audit = audit;
        this.webhooks = webhooks;
        this.clock = clock;
    }

    /**
     * @param event   the locked event
     * @param traceId trace id of the request that freed the seats
     * @return number of promoted bookings
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int promote(EventEntity event, String traceId) {
        Instant now = clock.now();
        if (event.wireStatus(now) != EventStatus.PUBLISHED) {
            return 0;
        }
        bookings.flush();
        int free = event.getCapacity() - counters.of(event.getId()).seatsTaken();
        List<BookingEntity> waitlist = bookings.findByEventIdAndStatusInOrderBySeqAsc(event.getId(),
                List.of(BookingStatus.WAITLISTED));
        Map<UUID, Integer> positions = queries.positions(List.of(event.getId()));
        int promoted = 0;
        for (BookingEntity booking : waitlist) {
            if (free <= 0) {
                break;
            }
            if (booking.getSeats() > free) {
                continue;
            }
            Views.Booking before = Views.Booking.of(booking, positions.get(booking.getId()));
            booking.transition(BookingStatus.CONFIRMED, now);
            free -= booking.getSeats();
            promoted++;
            Views.Booking after = Views.Booking.of(booking, null);
            audit.record(booking.getOrgId(), null, "booking.promote", "booking", booking.getId(), before, after, traceId);
            webhooks.booking("booking.promoted", after);
        }
        return promoted;
    }
}
