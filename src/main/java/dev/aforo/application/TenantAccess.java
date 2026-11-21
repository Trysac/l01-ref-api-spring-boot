package dev.aforo.application;

import dev.aforo.application.model.EventEntity;
import dev.aforo.application.port.EventRepository;
import dev.aforo.application.port.MembershipRepository;
import dev.aforo.domain.EventStatus;
import dev.aforo.domain.Role;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Tenant evaluator (RN-11, spec §3.1 steps 2 and 3): resources of an organization the caller is
 * not a member of are {@code 404}, never {@code 403}; the role matrix answers {@code 403} only
 * to members of the organization.
 */
@Component
public class TenantAccess {

    private final MembershipRepository memberships;
    private final EventRepository events;

    TenantAccess(MembershipRepository memberships, EventRepository events) {
        this.memberships = memberships;
        this.events = events;
    }

    /**
     * The caller inside an organization.
     *
     * @param orgId  organization
     * @param userId caller
     * @param role   caller role
     */
    public record Tenant(UUID orgId, UUID userId, Role role) {

        /** @return true for staff and owner */
        public boolean staffOrOwner() {
            return role.isStaffOrOwner();
        }

        /** 403 unless the caller is staff or owner. */
        public void requireStaffOrOwner() {
            if (!role.isStaffOrOwner()) {
                throw ApiException.of(ProblemCode.FORBIDDEN);
            }
        }

        /** 403 unless the caller is owner. */
        public void requireOwner() {
            if (role != Role.OWNER) {
                throw ApiException.of(ProblemCode.FORBIDDEN);
            }
        }
    }

    /**
     * Step 2 of the precedence: the caller must be a member of the organization.
     *
     * @param caller   authenticated caller
     * @param orgIdRaw organization id from the path
     * @return the tenant
     */
    public Tenant member(Caller caller, String orgIdRaw) {
        UUID orgId = id(orgIdRaw);
        Role role = memberships.findRole(orgId, caller.userId()).orElseThrow(TenantAccess::notFound);
        return new Tenant(orgId, caller.userId(), role);
    }

    /**
     * An event the tenant can see: drafts are invisible to members (RN-01).
     *
     * @param tenant     tenant
     * @param eventIdRaw event id from the path
     * @return the event (not locked)
     */
    public EventEntity visibleEvent(Tenant tenant, String eventIdRaw) {
        EventEntity event = events.findByIdAndOrgId(id(eventIdRaw), tenant.orgId()).orElseThrow(TenantAccess::notFound);
        requireVisible(tenant, event);
        return event;
    }

    /**
     * Throws 404 when a member looks at a draft.
     *
     * @param tenant tenant
     * @param event  event of the tenant organization
     */
    public void requireVisible(Tenant tenant, EventEntity event) {
        if (event.getStatus() == EventStatus.DRAFT && !tenant.staffOrOwner()) {
            throw notFound();
        }
    }

    /**
     * Parses a path id; a malformed id cannot name an existing resource, so it is {@code 404}.
     *
     * @param raw path segment
     * @return the id
     */
    public static UUID id(String raw) {
        return Wire.parseUuid(raw).orElseThrow(TenantAccess::notFound);
    }

    /** @return a {@code 404 not-found} */
    public static ApiException notFound() {
        return ApiException.of(ProblemCode.NOT_FOUND);
    }
}
