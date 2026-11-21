package dev.aforo.application;

import dev.aforo.application.model.BookingEntity;
import dev.aforo.application.port.BookingRepository;
import dev.aforo.application.view.Views;
import dev.aforo.domain.BookingStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Booking listings (keyset by {@code createdAt}, then creation sequence) and the derived
 * {@code waitlistPosition}: 1 + waitlisted bookings of the same event created before (FIFO).
 */
@Component
public class BookingQueries {

    private final EntityManager em;
    private final BookingRepository bookings;

    BookingQueries(EntityManager em, BookingRepository bookings) {
        this.em = em;
        this.bookings = bookings;
    }

    /**
     * Bookings of one event, oldest first.
     *
     * @param eventId    event
     * @param status     status filter or null
     * @param afterAt    createdAt of the previous page's last row, or null
     * @param afterSeq   its sequence
     * @param limit      rows to fetch
     * @return bookings
     */
    public List<BookingEntity> ofEvent(UUID eventId, BookingStatus status, Instant afterAt, long afterSeq, int limit) {
        StringBuilder jpql = new StringBuilder("select b from BookingEntity b where b.eventId = :eventId");
        if (status != null) {
            jpql.append(" and b.status = :status");
        }
        if (afterAt != null) {
            jpql.append(" and (b.createdAt > :at or (b.createdAt = :at and b.seq > :seq))");
        }
        jpql.append(" order by b.createdAt, b.seq");
        TypedQuery<BookingEntity> q = em.createQuery(jpql.toString(), BookingEntity.class).setParameter("eventId", eventId);
        if (status != null) {
            q.setParameter("status", status);
        }
        if (afterAt != null) {
            q.setParameter("at", afterAt).setParameter("seq", afterSeq);
        }
        return q.setMaxResults(limit).getResultList();
    }

    /**
     * Bookings of a user in an organization, newest first.
     *
     * @param orgId     organization
     * @param userId    user
     * @param status    status filter or null
     * @param beforeAt  createdAt of the previous page's last row, or null
     * @param beforeSeq its sequence
     * @param limit     rows to fetch
     * @return bookings
     */
    public List<BookingEntity> ofUser(UUID orgId, UUID userId, BookingStatus status, Instant beforeAt, long beforeSeq,
                                      int limit) {
        StringBuilder jpql = new StringBuilder(
                "select b from BookingEntity b where b.orgId = :orgId and b.userId = :userId");
        if (status != null) {
            jpql.append(" and b.status = :status");
        }
        if (beforeAt != null) {
            jpql.append(" and (b.createdAt < :at or (b.createdAt = :at and b.seq < :seq))");
        }
        jpql.append(" order by b.createdAt desc, b.seq desc");
        TypedQuery<BookingEntity> q = em.createQuery(jpql.toString(), BookingEntity.class)
                .setParameter("orgId", orgId).setParameter("userId", userId);
        if (status != null) {
            q.setParameter("status", status);
        }
        if (beforeAt != null) {
            q.setParameter("at", beforeAt).setParameter("seq", beforeSeq);
        }
        return q.setMaxResults(limit).getResultList();
    }

    /**
     * Attendees of an event (confirmed and checked in) by creation, for the CSV export.
     *
     * @param eventId event
     * @return bookings
     */
    public List<BookingEntity> attendees(UUID eventId) {
        return em.createQuery("""
                        select b from BookingEntity b where b.eventId = :eventId
                        and (b.status = :confirmed or b.status = :checkedIn) order by b.createdAt, b.seq""",
                        BookingEntity.class)
                .setParameter("eventId", eventId)
                .setParameter("confirmed", BookingStatus.CONFIRMED)
                .setParameter("checkedIn", BookingStatus.CHECKED_IN)
                .getResultList();
    }

    /**
     * @param list bookings
     * @return their wire views with waitlist positions
     */
    public List<Views.Booking> views(List<BookingEntity> list) {
        Map<UUID, Integer> positions = positions(list.stream()
                .filter(b -> b.getStatus() == BookingStatus.WAITLISTED).map(BookingEntity::getEventId).distinct().toList());
        return list.stream().map(b -> Views.Booking.of(b, positions.get(b.getId()))).toList();
    }

    /**
     * @param booking a booking
     * @return its wire view
     */
    public Views.Booking view(BookingEntity booking) {
        return views(List.of(booking)).get(0);
    }

    /**
     * @param eventIds events
     * @return waitlist position by booking id
     */
    public Map<UUID, Integer> positions(Collection<UUID> eventIds) {
        Map<UUID, Integer> result = new HashMap<>();
        if (eventIds.isEmpty()) {
            return result;
        }
        Map<UUID, Integer> next = new HashMap<>();
        for (Object[] row : bookings.waitlists(eventIds)) {
            UUID event = (UUID) row[0];
            int position = next.merge(event, 1, Integer::sum);
            result.put((UUID) row[1], position);
        }
        return result;
    }
}
