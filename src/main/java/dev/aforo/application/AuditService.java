package dev.aforo.application;

import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.AuditEntryEntity;
import dev.aforo.application.view.Views;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@code GET /audit} (owner): newest first, optional resource filters (RN-12). */
@Service
public class AuditService {

    private static final Set<String> RESOURCE_TYPES = Set.of("organization", "membership", "invitation", "venue", "event",
            "booking", "webhook", "calendar_token");

    private final EntityManager em;
    private final TenantAccess access;
    private final Cursors cursors;

    AuditService(EntityManager em, TenantAccess access, Cursors cursors) {
        this.em = em;
        this.access = access;
        this.cursors = cursors;
    }

    /**
     * @param caller       caller
     * @param orgId        raw organization id
     * @param limit        raw limit
     * @param cursor       raw cursor
     * @param resourceType raw resource type filter
     * @param resourceId   raw resource id filter
     * @return a page of entries
     */
    @Transactional(readOnly = true)
    public Page<Views.AuditEntry> list(Caller caller, String orgId, String limit, String cursor, String resourceType,
                                       String resourceId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        String scope = "audit:" + tenant.orgId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        if (resourceType != null && !RESOURCE_TYPES.contains(resourceType)) {
            throw ApiException.malformedParameter("resourceType");
        }
        UUID resource = resourceId == null ? null
                : Wire.parseUuid(resourceId).orElseThrow(() -> ApiException.malformedParameter("resourceId"));
        StringBuilder jpql = new StringBuilder("select a from AuditEntryEntity a where a.orgId = :orgId and a.seq < :before");
        if (resourceType != null) {
            jpql.append(" and a.resourceType = :type");
        }
        if (resource != null) {
            jpql.append(" and a.resourceId = :resource");
        }
        jpql.append(" order by a.seq desc");
        TypedQuery<AuditEntryEntity> query = em.createQuery(jpql.toString(), AuditEntryEntity.class)
                .setParameter("orgId", tenant.orgId())
                .setParameter("before", page.first() ? Long.MAX_VALUE : page.afterLong(0));
        if (resourceType != null) {
            query.setParameter("type", resourceType);
        }
        if (resource != null) {
            query.setParameter("resource", resource);
        }
        List<AuditEntryEntity> rows = query.setMaxResults(page.limit() + 1).getResultList();
        Page<AuditEntryEntity> slice = cursors.page(rows, page.limit(), a -> new Object[] {a.getSeq()}, scope);
        return new Page<>(slice.data().stream().map(Views.AuditEntry::of).toList(), slice.nextCursor());
    }
}
