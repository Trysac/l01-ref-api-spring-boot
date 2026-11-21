package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.InvitationEntity;
import dev.aforo.application.model.MembershipEntity;
import dev.aforo.application.model.OrganizationEntity;
import dev.aforo.application.model.UserEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.InvitationRepository;
import dev.aforo.application.port.MembershipRepository;
import dev.aforo.application.port.OrganizationRepository;
import dev.aforo.application.port.UserRepository;
import dev.aforo.application.view.Views;
import dev.aforo.application.view.Views.Tagged;
import dev.aforo.domain.InvitationStatus;
import dev.aforo.domain.Role;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Uniform invitations (RN-15, spec 2.0, issue #3): {@code addMember} records an invitation for any
 * email without looking the account up, and the invitee accepts it to become a member.
 */
@Service
public class InvitationService {

    private static final List<String> WIRE_STATUSES = List.of("pending", "accepted", "revoked",
            InvitationStatus.EXPIRED);

    private final InvitationRepository invitations;
    private final MembershipRepository memberships;
    private final UserRepository users;
    private final OrganizationRepository orgs;
    private final EntityManager em;
    private final TenantAccess access;
    private final Cursors cursors;
    private final AuditLog audit;
    private final BusinessClock clock;

    InvitationService(InvitationRepository invitations, MembershipRepository memberships, UserRepository users,
                      OrganizationRepository orgs, EntityManager em, TenantAccess access, Cursors cursors,
                      AuditLog audit, BusinessClock clock) {
        this.invitations = invitations;
        this.memberships = memberships;
        this.users = users;
        this.orgs = orgs;
        this.em = em;
        this.access = access;
        this.cursors = cursors;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * {@code addMember}: the pending invitation of (org, lower-case email), created if there is
     * none. The path never reads the users table, so known, unknown and member emails get the
     * same answer. A repeat returns the pending invitation unchanged and is not audited. The
     * organization row lock serializes concurrent invites of one email into one invitation.
     *
     * @param caller caller (owner)
     * @param orgId  raw organization id
     * @param body   {@code MembershipCreate}
     * @return the invitation
     */
    @Transactional
    public Views.Invitation invite(Caller caller, String orgId, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        JsonNode json = body.read("MembershipCreate");
        Role role = Role.fromWire(json.get("role").asText()).orElseThrow();
        String email = UserEntity.normalize(json.get("email").asText());
        Instant now = clock.now();
        orgs.lockById(tenant.orgId());
        List<InvitationEntity> pending = invitations.findPending(tenant.orgId(), email, now, Limit.of(1));
        if (!pending.isEmpty()) {
            return Views.Invitation.of(pending.get(0), now);
        }
        InvitationEntity invitation = invitations.saveAndFlush(
                new InvitationEntity(UUID.randomUUID(), tenant.orgId(), email, role, now));
        Views.Invitation view = Views.Invitation.of(invitation, now);
        audit.record(tenant.orgId(), caller.userId(), "invitation.create", "invitation", invitation.getId(), null,
                view, caller.traceId());
        return view;
    }

    /**
     * Owner listing, newest first, optionally filtered by wire status.
     *
     * @param caller caller (owner)
     * @param orgId  raw organization id
     * @param limit  raw limit
     * @param cursor raw cursor
     * @param status raw wire status or null
     * @return a page
     */
    @Transactional(readOnly = true)
    public Page<Views.Invitation> list(Caller caller, String orgId, String limit, String cursor, String status) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        String scope = "invitations:" + tenant.orgId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        if (status != null && !WIRE_STATUSES.contains(status)) {
            throw ApiException.malformedParameter("status");
        }
        Instant now = clock.now();
        StringBuilder jpql = new StringBuilder(
                "select i from InvitationEntity i where i.orgId = :orgId and i.seq < :before");
        InvitationStatus stored = status == null ? null
                : InvitationStatus.fromWire(status).orElse(InvitationStatus.PENDING);
        if (stored != null) {
            jpql.append(" and i.status = :status");
            if (stored == InvitationStatus.PENDING) {
                jpql.append(status.equals(InvitationStatus.EXPIRED) ? " and i.expiresAt <= :now"
                        : " and i.expiresAt > :now");
            }
        }
        jpql.append(" order by i.seq desc");
        TypedQuery<InvitationEntity> query = em.createQuery(jpql.toString(), InvitationEntity.class)
                .setParameter("orgId", tenant.orgId())
                .setParameter("before", page.first() ? Long.MAX_VALUE : page.afterLong(0));
        if (stored != null) {
            query.setParameter("status", stored);
            if (stored == InvitationStatus.PENDING) {
                query.setParameter("now", now);
            }
        }
        List<InvitationEntity> rows = query.setMaxResults(page.limit() + 1).getResultList();
        Page<InvitationEntity> slice = cursors.page(rows, page.limit(), i -> new Object[] {i.getSeq()}, scope);
        return new Page<>(slice.data().stream().map(i -> Views.Invitation.of(i, now)).toList(), slice.nextCursor());
    }

    /**
     * Revokes a pending invitation ({@code 204}, audited). Idempotent: a revoked or expired one
     * answers {@code 204} with no audit; an accepted one is {@code 409 invalid-transition}; an
     * unknown one or one of another organization is {@code 404}. The row lock makes concurrent
     * revokes write one audit entry.
     *
     * @param caller       caller (owner)
     * @param orgId        raw organization id
     * @param invitationId raw invitation id
     */
    @Transactional
    public void revoke(Caller caller, String orgId, String invitationId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        InvitationEntity invitation = invitations.lockByIdAndOrgId(TenantAccess.id(invitationId), tenant.orgId())
                .orElseThrow(TenantAccess::notFound);
        tenant.requireOwner();
        Instant now = clock.now();
        String wire = invitation.wireStatus(now);
        if (wire.equals(InvitationStatus.ACCEPTED.wire())) {
            throw ApiException.of(ProblemCode.INVALID_TRANSITION);
        }
        if (!wire.equals(InvitationStatus.PENDING.wire())) {
            return;
        }
        Views.Invitation before = Views.Invitation.of(invitation, now);
        invitation.revoke();
        audit.record(tenant.orgId(), caller.userId(), "invitation.revoke", "invitation", invitation.getId(), before,
                Views.Invitation.of(invitation, now), caller.traceId());
    }

    /**
     * The caller's pending, unexpired invitations (email matched case-insensitively), newest
     * first, each with its organization name.
     *
     * @param caller caller
     * @param limit  raw limit
     * @param cursor raw cursor
     * @return a page
     */
    @Transactional(readOnly = true)
    public Page<Views.MyInvitation> mine(Caller caller, String limit, String cursor) {
        String scope = "myinvitations:" + caller.userId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        Instant now = clock.now();
        List<InvitationEntity> rows = invitations.mine(callerEmail(caller),
                page.first() ? Long.MAX_VALUE : page.afterLong(0), now, Limit.of(page.limit() + 1));
        Page<InvitationEntity> slice = cursors.page(rows, page.limit(), i -> new Object[] {i.getSeq()}, scope);
        Map<UUID, String> names = orgs.findAllById(slice.data().stream().map(InvitationEntity::getOrgId).distinct()
                .toList()).stream().collect(Collectors.toMap(OrganizationEntity::getId, OrganizationEntity::getName));
        return new Page<>(slice.data().stream().map(i -> Views.MyInvitation.of(i, names.get(i.getOrgId()), now))
                .toList(), slice.nextCursor());
    }

    /**
     * Accepts an invitation addressed to the caller: creates the membership with the invited
     * role and marks the invitation accepted (audited {@code invitation.accept} and
     * {@code membership.create}, actor the caller). Anything that is not a pending, unexpired
     * invitation addressed to the caller is {@code 404}; a caller who is already a member is
     * {@code 409 member-exists}. The invitation row lock makes concurrent accepts create one
     * membership.
     *
     * @param caller       caller (the invitee)
     * @param invitationId raw invitation id
     * @return the membership and its ETag
     */
    @Transactional
    public Tagged<Views.Membership> accept(Caller caller, String invitationId) {
        UUID id = TenantAccess.id(invitationId);
        UserEntity user = users.findById(caller.userId()).orElseThrow(TenantAccess::notFound);
        Instant now = clock.now();
        InvitationEntity invitation = invitations.lockById(id)
                .filter(i -> i.wireStatus(now).equals(InvitationStatus.PENDING.wire()))
                .filter(i -> i.getEmail().equals(UserEntity.normalize(user.getEmail())))
                .orElseThrow(TenantAccess::notFound);
        UUID orgId = invitation.getOrgId();
        if (memberships.existsByOrgIdAndUserId(orgId, user.getId())) {
            throw ApiException.of(ProblemCode.MEMBER_EXISTS);
        }
        MembershipEntity membership;
        try {
            membership = memberships.saveAndFlush(
                    new MembershipEntity(UUID.randomUUID(), orgId, user.getId(), invitation.getRole(), now));
        } catch (DataIntegrityViolationException e) {
            if (UniqueViolations.of(e, "memberships_org_user_uq")) {
                throw ApiException.of(ProblemCode.MEMBER_EXISTS);
            }
            throw e;
        }
        Views.Invitation before = Views.Invitation.of(invitation, now);
        invitation.accept();
        audit.record(orgId, caller.userId(), "invitation.accept", "invitation", invitation.getId(), before,
                Views.Invitation.of(invitation, now), caller.traceId());
        Views.Membership view = Views.Membership.of(membership, user);
        // The membership resource is addressed by its user id (/members/{userId}), as the suite reads it.
        audit.record(orgId, caller.userId(), "membership.create", "membership", user.getId(), null, view,
                caller.traceId());
        return new Tagged<>(view, Wire.etag(membership.getId(), membership.getVersion()));
    }

    private String callerEmail(Caller caller) {
        return users.findById(caller.userId()).map(u -> UserEntity.normalize(u.getEmail()))
                .orElseThrow(TenantAccess::notFound);
    }
}
