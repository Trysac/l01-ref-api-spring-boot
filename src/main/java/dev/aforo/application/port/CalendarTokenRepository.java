package dev.aforo.application.port;

import dev.aforo.application.model.CalendarTokenEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of calendar tokens. */
public interface CalendarTokenRepository extends JpaRepository<CalendarTokenEntity, UUID> {

    /**
     * @param id    token id
     * @param orgId organization
     * @return the token of that organization
     */
    Optional<CalendarTokenEntity> findByIdAndOrgId(UUID id, UUID orgId);
}
