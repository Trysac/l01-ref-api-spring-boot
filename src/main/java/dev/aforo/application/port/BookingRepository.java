package dev.aforo.application.port;

import dev.aforo.application.model.BookingEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of bookings (part A only reads counters; part B adds the commands). */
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
}
