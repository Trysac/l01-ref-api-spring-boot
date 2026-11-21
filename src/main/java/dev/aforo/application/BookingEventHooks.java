package dev.aforo.application;

import dev.aforo.application.model.BookingEntity;
import dev.aforo.application.model.EventEntity;
import dev.aforo.application.port.BookingRepository;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.EventHooks;
import dev.aforo.application.view.Views;
import dev.aforo.domain.BookingStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Booking side of event changes, inside the transaction that holds the event row lock:
 * RN-06 promotion when the capacity grows, RN-10 cascade when the event is cancelled, and the
 * {@code event.updated} / {@code event.cancelled} notifications.
 */
@Component
class BookingEventHooks implements EventHooks {

    private static final List<BookingStatus> CANCELLABLE = List.of(BookingStatus.CONFIRMED, BookingStatus.WAITLISTED);

    private final BookingRepository bookings;
    private final BookingQueries queries;
    private final EventCounters counters;
    private final Promotions promotions;
    private final AuditLog audit;
    private final WebhookEvents webhooks;
    private final BusinessClock clock;

    BookingEventHooks(BookingRepository bookings, BookingQueries queries, EventCounters counters,
                      Promotions promotions, AuditLog audit, WebhookEvents webhooks, BusinessClock clock) {
        this.bookings = bookings;
        this.queries = queries;
        this.counters = counters;
        this.promotions = promotions;
        this.audit = audit;
        this.webhooks = webhooks;
        this.clock = clock;
    }

    @Override
    public void afterUpdate(EventEntity event, int previousCapacity, String traceId) {
        if (event.getCapacity() > previousCapacity) {
            promotions.promote(event, traceId);
        }
        bookings.flush();
        webhooks.event("event.updated", Views.Event.of(event, counters.of(event.getId()), clock.now()));
    }

    @Override
    public void afterCancel(EventEntity event, UUID actorId, String traceId) {
        Instant now = clock.now();
        Map<UUID, Integer> positions = queries.positions(List.of(event.getId()));
        for (BookingEntity booking : bookings.findByEventIdAndStatusInOrderBySeqAsc(event.getId(), CANCELLABLE)) {
            Views.Booking before = Views.Booking.of(booking, positions.get(booking.getId()));
            booking.transition(BookingStatus.CANCELLED, now);
            Views.Booking after = Views.Booking.of(booking, null);
            audit.record(event.getOrgId(), actorId, "booking.cancel", "booking", booking.getId(), before, after, traceId);
            webhooks.booking("booking.cancelled", after);
        }
        bookings.flush();
        webhooks.event("event.cancelled", Views.Event.of(event, counters.of(event.getId()), now));
    }
}
