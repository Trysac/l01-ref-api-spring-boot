package dev.aforo.application.port;

import dev.aforo.application.model.OutboxEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of the outbox. */
public interface OutboxRepository extends JpaRepository<OutboxEntity, UUID> {
}
