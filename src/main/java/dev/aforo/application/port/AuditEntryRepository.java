package dev.aforo.application.port;

import dev.aforo.application.model.AuditEntryEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of audit entries (the listing endpoint is part B). */
public interface AuditEntryRepository extends JpaRepository<AuditEntryEntity, UUID> {
}
