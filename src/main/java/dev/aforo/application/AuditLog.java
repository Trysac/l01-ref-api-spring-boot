package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.model.AuditEntryEntity;
import dev.aforo.application.port.AuditEntryRepository;
import dev.aforo.application.port.BusinessClock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends audit entries (RN-12) in the transaction of the mutation. Part B adds the listing
 * endpoint and the booking actions; every caller passes the wire representations before and
 * after the change and the patch is derived here.
 */
@Component
public class AuditLog {

    private final AuditEntryRepository entries;
    private final BusinessClock clock;

    AuditLog(AuditEntryRepository entries, BusinessClock clock) {
        this.entries = entries;
        this.clock = clock;
    }

    /**
     * Records one mutation.
     *
     * @param orgId        organization
     * @param actorId      actor (null for system actions such as promotions)
     * @param action       {@code <resourceType>.<verb>}
     * @param resourceType resource type of the contract
     * @param resourceId   resource id
     * @param before       wire representation before (null for creations)
     * @param after        wire representation after (null for removals)
     * @param traceId      trace id of the request
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID orgId, UUID actorId, String action, String resourceType, UUID resourceId,
                       Object before, Object after, String traceId) {
        JsonNode beforeNode = before == null ? null : Json.tree(before);
        JsonNode afterNode = after == null ? null : Json.tree(after);
        entries.save(new AuditEntryEntity(UUID.randomUUID(), orgId, clock.now(), actorId, action, resourceType,
                resourceId, beforeNode == null ? null : beforeNode.toString(),
                afterNode == null ? null : afterNode.toString(),
                Json.diff(beforeNode, afterNode).toString(), traceId));
    }
}
