package dev.aforo.application.port;

import dev.aforo.application.model.CalendarTokenEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of calendar tokens. */
public interface CalendarTokenRepository extends JpaRepository<CalendarTokenEntity, UUID> {

    /**
     * @param id    token id
     * @param orgId organization
     * @return the token of that organization
     */
    Optional<CalendarTokenEntity> findByIdAndOrgId(UUID id, UUID orgId);

    /**
     * @param id    token id
     * @param orgId organization
     * @return the token of that organization, row-locked (concurrent revokes audit once)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from CalendarTokenEntity t where t.id = :id and t.orgId = :orgId")
    Optional<CalendarTokenEntity> lockByIdAndOrgId(@Param("id") UUID id, @Param("orgId") UUID orgId);
}
