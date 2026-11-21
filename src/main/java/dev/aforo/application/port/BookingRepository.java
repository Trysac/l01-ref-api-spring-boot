package dev.aforo.application.port;

import dev.aforo.application.model.BookingEntity;
import dev.aforo.domain.BookingStatus;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of bookings. Filtered listings live in {@code BookingQueries}. */
public interface BookingRepository extends JpaRepository<BookingEntity, UUID> {

    /**
     * Seat counters per event: {@code [eventId, seatsTaken, waitlistTaken]}.
     *
     * @param eventIds events
     * @return one row per event that has bookings
     */
    @Query("""
            select b.eventId,
                   sum(case when b.status = dev.aforo.domain.BookingStatus.CONFIRMED
                              or b.status = dev.aforo.domain.BookingStatus.CHECKED_IN then b.seats else 0 end),
                   sum(case when b.status = dev.aforo.domain.BookingStatus.WAITLISTED then b.seats else 0 end)
            from BookingEntity b
            where b.eventId in :eventIds
            group by b.eventId""")
    List<Object[]> counters(@Param("eventIds") Collection<UUID> eventIds);

    /**
     * Who a booking belongs to, without loading the entity (it is loaded after the event lock).
     *
     * @param id    booking
     * @param orgId organization
     * @return at most one row {@code [eventId, userId]}
     */
    @Query("select b.eventId, b.userId from BookingEntity b where b.id = :id and b.orgId = :orgId")
    List<Object[]> owner(@Param("id") UUID id, @Param("orgId") UUID orgId);

    /**
     * RN-02 under the event lock.
     *
     * @param eventId  event
     * @param userId   user
     * @param statuses active statuses
     * @return true when the user already holds an active booking
     */
    boolean existsByEventIdAndUserIdAndStatusIn(UUID eventId, UUID userId, Collection<BookingStatus> statuses);

    /**
     * @param eventId  event
     * @param statuses statuses
     * @return bookings in creation order (waitlist FIFO, cascade)
     */
    List<BookingEntity> findByEventIdAndStatusInOrderBySeqAsc(UUID eventId, Collection<BookingStatus> statuses);

    /**
     * Waitlisted booking ids of the given events in FIFO order: {@code [eventId, bookingId]}.
     *
     * @param eventIds events
     * @return rows by event then creation order
     */
    @Query("""
            select b.eventId, b.id from BookingEntity b
            where b.eventId in :eventIds and b.status = dev.aforo.domain.BookingStatus.WAITLISTED
            order by b.eventId, b.seq""")
    List<Object[]> waitlists(@Param("eventIds") Collection<UUID> eventIds);
}
