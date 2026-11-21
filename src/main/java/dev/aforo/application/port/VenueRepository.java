package dev.aforo.application.port;

import dev.aforo.application.model.VenueEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of venues. */
public interface VenueRepository extends JpaRepository<VenueEntity, UUID> {

    /**
     * @param id    venue
     * @param orgId organization
     * @return the venue when it belongs to the organization
     */
    Optional<VenueEntity> findByIdAndOrgId(UUID id, UUID orgId);

    /**
     * @param id    venue
     * @param orgId organization
     * @return the venue, row-locked
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from VenueEntity v where v.id = :id and v.orgId = :orgId")
    Optional<VenueEntity> lockByIdAndOrgId(@Param("id") UUID id, @Param("orgId") UUID orgId);

    /**
     * @param orgId organization
     * @param after sequence of the last row of the previous page
     * @param limit page size
     * @return venues by creation order
     */
    @Query("select v from VenueEntity v where v.orgId = :orgId and v.seq > :after order by v.seq")
    List<VenueEntity> page(@Param("orgId") UUID orgId, @Param("after") long after, Limit limit);
}
