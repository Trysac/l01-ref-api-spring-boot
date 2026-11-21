package dev.aforo.application.port;

import dev.aforo.application.model.EventEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of events. Listing with filters lives in {@code EventQueries}. */
public interface EventRepository extends JpaRepository<EventEntity, UUID> {

    /**
     * @param id    event
     * @param orgId organization
     * @return the event when it belongs to the organization
     */
    Optional<EventEntity> findByIdAndOrgId(UUID id, UUID orgId);

    /**
     * The pessimistic lock of the concurrency strategy: {@code SELECT ... FOR UPDATE} on the
     * event row. Every change of the event or of its bookings takes it first.
     *
     * @param id    event
     * @param orgId organization
     * @return the locked event
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from EventEntity e where e.id = :id and e.orgId = :orgId")
    Optional<EventEntity> lockByIdAndOrgId(@Param("id") UUID id, @Param("orgId") UUID orgId);
}
