package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.MembershipEntity;
import dev.aforo.application.model.UserEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.MembershipRepository;
import dev.aforo.application.port.OrganizationRepository;
import dev.aforo.application.port.UserRepository;
import dev.aforo.application.view.Views;
import dev.aforo.application.view.Views.Tagged;
import dev.aforo.domain.MembershipRules;
import dev.aforo.domain.Role;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Members of an organization: list, add, get, change role, remove; last-owner rule. */
@Service
public class MemberService {

    private final MembershipRepository memberships;
    private final UserRepository users;
    private final OrganizationRepository orgs;
    private final TenantAccess access;
    private final Cursors cursors;
    private final AuditLog audit;
    private final BusinessClock clock;

    MemberService(MembershipRepository memberships, UserRepository users, OrganizationRepository orgs,
                  TenantAccess access, Cursors cursors, AuditLog audit, BusinessClock clock) {
        this.memberships = memberships;
        this.users = users;
        this.orgs = orgs;
        this.access = access;
        this.cursors = cursors;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Staff or owner; by membership creation order.
     *
     * @param caller caller
     * @param orgId  raw organization id
     * @param limit  raw limit
     * @param cursor raw cursor
     * @return a page
     */
    @Transactional(readOnly = true)
    public Page<Views.Membership> list(Caller caller, String orgId, String limit, String cursor) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireStaffOrOwner();
        String scope = "members:" + tenant.orgId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        List<MembershipEntity> rows = memberships.page(tenant.orgId(), page.afterLong(0), Limit.of(page.limit() + 1));
        Page<MembershipEntity> slice = cursors.page(rows, page.limit(), m -> new Object[] {m.getSeq()}, scope);
        Map<UUID, UserEntity> byId = users.findAllById(slice.data().stream().map(MembershipEntity::getUserId).toList())
                .stream().collect(Collectors.toMap(UserEntity::getId, Function.identity()));
        return new Page<>(slice.data().stream().map(m -> Views.Membership.of(m, byId.get(m.getUserId()))).toList(),
                slice.nextCursor());
    }

    /**
     * Owner adds an existing user by email ({@code 404} unknown user, {@code 409 member-exists}).
     *
     * @param caller caller
     * @param orgId  raw organization id
     * @param body   request body
     * @return the membership and its ETag
     */
    @Transactional
    public Tagged<Views.Membership> add(Caller caller, String orgId, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        JsonNode json = body.read("MembershipCreate");
        Role role = Role.fromWire(json.get("role").asText()).orElseThrow();
        UserEntity user = users.findByEmailNormalized(UserEntity.normalize(json.get("email").asText()))
                .orElseThrow(TenantAccess::notFound);
        if (memberships.findByOrgIdAndUserId(tenant.orgId(), user.getId()).isPresent()) {
            throw ApiException.of(ProblemCode.MEMBER_EXISTS);
        }
        MembershipEntity membership;
        try {
            membership = memberships.saveAndFlush(
                    new MembershipEntity(UUID.randomUUID(), tenant.orgId(), user.getId(), role, clock.now()));
        } catch (DataIntegrityViolationException e) {
            if (UniqueViolations.of(e, "memberships_org_user_uq")) {
                throw ApiException.of(ProblemCode.MEMBER_EXISTS);
            }
            throw e;
        }
        Views.Membership view = Views.Membership.of(membership, user);
        audit.record(tenant.orgId(), caller.userId(), "membership.create", "membership", membership.getId(), null,
                view, caller.traceId());
        return new Tagged<>(view, Wire.etag(membership.getId(), membership.getVersion()));
    }

    /**
     * Staff, owner, or the member itself.
     *
     * @param caller caller
     * @param orgId  raw organization id
     * @param userId raw user id
     * @return the membership and its ETag
     */
    @Transactional(readOnly = true)
    public Tagged<Views.Membership> get(Caller caller, String orgId, String userId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        MembershipEntity membership = memberships.findByOrgIdAndUserId(tenant.orgId(), TenantAccess.id(userId))
                .orElseThrow(TenantAccess::notFound);
        if (!tenant.staffOrOwner() && !membership.getUserId().equals(caller.userId())) {
            throw ApiException.of(ProblemCode.FORBIDDEN);
        }
        return tagged(membership);
    }

    /**
     * Owner changes a role; requires {@code If-Match}; the last owner cannot be demoted.
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param userId  raw user id
     * @param ifMatch raw If-Match
     * @param body    request body
     * @return the membership and its new ETag
     */
    @Transactional
    public Tagged<Views.Membership> changeRole(Caller caller, String orgId, String userId, String ifMatch,
                                               Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        UUID target = TenantAccess.id(userId);
        if (!memberships.existsByOrgIdAndUserId(tenant.orgId(), target)) {
            throw TenantAccess.notFound();
        }
        tenant.requireOwner();
        Preconditions.checkHeaderShape("If-Match", ifMatch);
        JsonNode json = body.read("MembershipUpdate");
        Role next = Role.fromWire(json.get("role").asText()).orElseThrow();
        orgs.lockById(tenant.orgId());
        requireOwnerAfterLock(tenant);
        MembershipEntity membership = memberships.findByOrgIdAndUserId(tenant.orgId(), target)
                .orElseThrow(TenantAccess::notFound);
        long owners = memberships.countByOrgIdAndRole(tenant.orgId(), Role.OWNER);
        Preconditions.requireIfMatch(ifMatch, Wire.etag(membership.getId(), membership.getVersion()));
        if (MembershipRules.removesLastOwner(membership.getRole(), next, owners)) {
            throw ApiException.of(ProblemCode.LAST_OWNER);
        }
        if (membership.getRole() == next) {
            return tagged(membership);
        }
        UserEntity user = users.findById(target).orElseThrow(TenantAccess::notFound);
        Views.Membership before = Views.Membership.of(membership, user);
        membership.changeRole(next, clock.now());
        Views.Membership after = Views.Membership.of(membership, user);
        audit.record(tenant.orgId(), caller.userId(), "membership.update", "membership", membership.getId(), before,
                after, caller.traceId());
        return new Tagged<>(after, Wire.etag(membership.getId(), membership.getVersion()));
    }

    /**
     * Owner removes a member; requires {@code If-Match}; the last owner cannot be removed.
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param userId  raw user id
     * @param ifMatch raw If-Match
     */
    @Transactional
    public void remove(Caller caller, String orgId, String userId, String ifMatch) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        UUID target = TenantAccess.id(userId);
        if (!memberships.existsByOrgIdAndUserId(tenant.orgId(), target)) {
            throw TenantAccess.notFound();
        }
        tenant.requireOwner();
        Preconditions.checkHeaderShape("If-Match", ifMatch);
        orgs.lockById(tenant.orgId());
        requireOwnerAfterLock(tenant);
        MembershipEntity membership = memberships.findByOrgIdAndUserId(tenant.orgId(), target)
                .orElseThrow(TenantAccess::notFound);
        long owners = memberships.countByOrgIdAndRole(tenant.orgId(), Role.OWNER);
        Preconditions.requireIfMatch(ifMatch, Wire.etag(membership.getId(), membership.getVersion()));
        if (MembershipRules.removesLastOwner(membership.getRole(), null, owners)) {
            throw ApiException.of(ProblemCode.LAST_OWNER);
        }
        UserEntity user = users.findById(target).orElseThrow(TenantAccess::notFound);
        Views.Membership before = Views.Membership.of(membership, user);
        memberships.delete(membership);
        audit.record(tenant.orgId(), caller.userId(), "membership.delete", "membership", membership.getId(), before,
                null, caller.traceId());
    }

    /**
     * The role read before the organization lock may be stale (a concurrent demotion of the
     * caller): authorize again on a fresh read once the lock is held.
     */
    private void requireOwnerAfterLock(TenantAccess.Tenant tenant) {
        Role role = memberships.findRole(tenant.orgId(), tenant.userId()).orElseThrow(TenantAccess::notFound);
        new TenantAccess.Tenant(tenant.orgId(), tenant.userId(), role).requireOwner();
    }

    private Tagged<Views.Membership> tagged(MembershipEntity membership) {
        UserEntity user = users.findById(membership.getUserId()).orElseThrow(TenantAccess::notFound);
        return new Tagged<>(Views.Membership.of(membership, user), Wire.etag(membership.getId(), membership.getVersion()));
    }
}
