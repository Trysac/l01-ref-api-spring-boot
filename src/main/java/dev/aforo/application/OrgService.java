package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.MembershipEntity;
import dev.aforo.application.model.OrganizationEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.MembershipRepository;
import dev.aforo.application.port.OrganizationRepository;
import dev.aforo.application.view.Views;
import dev.aforo.domain.Role;
import java.time.Instant;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Organizations: list mine, create (the caller becomes owner), get (RN-11). */
@Service
public class OrgService {

    private final OrganizationRepository orgs;
    private final MembershipRepository memberships;
    private final TenantAccess access;
    private final Cursors cursors;
    private final AuditLog audit;
    private final BusinessClock clock;

    OrgService(OrganizationRepository orgs, MembershipRepository memberships, TenantAccess access, Cursors cursors,
               AuditLog audit, BusinessClock clock) {
        this.orgs = orgs;
        this.memberships = memberships;
        this.access = access;
        this.cursors = cursors;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Organizations where the caller is a member, by creation order.
     *
     * @param caller caller
     * @param limit  raw limit
     * @param cursor raw cursor
     * @return a page
     */
    @Transactional(readOnly = true)
    public Page<Views.Organization> list(Caller caller, String limit, String cursor) {
        String scope = "orgs:" + caller.userId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        var rows = orgs.pageForUser(caller.userId(), page.afterLong(0), Limit.of(page.limit() + 1));
        Page<OrganizationEntity> slice = cursors.page(rows, page.limit(), o -> new Object[] {o.getSeq()}, scope);
        return new Page<>(slice.data().stream().map(Views.Organization::of).toList(), slice.nextCursor());
    }

    /**
     * Creates an organization owned by the caller ({@code 409 slug-taken}).
     *
     * @param caller caller
     * @param body   request body
     * @return the organization
     */
    @Transactional
    public Views.Organization create(Caller caller, Payload body) {
        JsonNode json = body.read("OrganizationCreate");
        String slug = json.get("slug").asText();
        if (orgs.existsBySlug(slug)) {
            throw ApiException.of(ProblemCode.SLUG_TAKEN);
        }
        Instant now = clock.now();
        String locale = json.hasNonNull("locale") ? json.get("locale").asText() : "en";
        OrganizationEntity org = new OrganizationEntity(UUID.randomUUID(), json.get("name").asText(), slug, locale, now);
        try {
            orgs.saveAndFlush(org);
        } catch (DataIntegrityViolationException e) {
            if (UniqueViolations.of(e, "slug")) {
                throw ApiException.of(ProblemCode.SLUG_TAKEN);
            }
            throw e;
        }
        memberships.save(new MembershipEntity(UUID.randomUUID(), org.getId(), caller.userId(), Role.OWNER, now));
        Views.Organization view = Views.Organization.of(org);
        audit.record(org.getId(), caller.userId(), "organization.create", "organization", org.getId(), null, view,
                caller.traceId());
        return view;
    }

    /**
     * @param caller caller
     * @param orgId  raw organization id
     * @return the organization ({@code 404} for non-members)
     */
    @Transactional(readOnly = true)
    public Views.Organization get(Caller caller, String orgId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        return Views.Organization.of(orgs.findById(tenant.orgId()).orElseThrow(TenantAccess::notFound));
    }
}
