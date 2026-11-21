package dev.aforo.web.api;

import dev.aforo.application.InvitationService;
import dev.aforo.application.MemberService;
import dev.aforo.application.OrgService;
import dev.aforo.application.Payload;
import dev.aforo.application.port.SchemaValidator;
import dev.aforo.application.view.Views;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Organizations and members. */
@RestController
public class OrgController {

    private static final String ORGS = "/api/v1/orgs";

    private final OrgService orgs;
    private final MemberService members;
    private final InvitationService invitations;
    private final SchemaValidator schemas;

    OrgController(OrgService orgs, MemberService members, InvitationService invitations, SchemaValidator schemas) {
        this.orgs = orgs;
        this.members = members;
        this.invitations = invitations;
        this.schemas = schemas;
    }

    @GetMapping(ORGS)
    ResponseEntity<byte[]> list(HttpServletRequest request, @RequestParam(required = false) String limit,
                                @RequestParam(required = false) String cursor) {
        return Responses.ok(orgs.list(RequestContext.caller(request), limit, cursor));
    }

    @PostMapping(ORGS)
    ResponseEntity<byte[]> create(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        Views.Organization org = orgs.create(RequestContext.caller(request), Payload.of(body, schemas));
        return Responses.created(ORGS + "/" + org.id(), org);
    }

    @GetMapping(ORGS + "/{orgId}")
    ResponseEntity<byte[]> get(HttpServletRequest request, @PathVariable String orgId) {
        return Responses.ok(orgs.get(RequestContext.caller(request), orgId));
    }

    @GetMapping(ORGS + "/{orgId}/members")
    ResponseEntity<byte[]> members(HttpServletRequest request, @PathVariable String orgId,
                                   @RequestParam(required = false) String limit,
                                   @RequestParam(required = false) String cursor) {
        return Responses.ok(members.list(RequestContext.caller(request), orgId, limit, cursor));
    }

    /** Spec 2.0 (RN-15): {@code 202} with the invitation, whatever the email. */
    @PostMapping(ORGS + "/{orgId}/members")
    ResponseEntity<byte[]> addMember(HttpServletRequest request, @PathVariable String orgId,
                                     @RequestBody(required = false) byte[] body) {
        Views.Invitation invitation = invitations.invite(RequestContext.caller(request), orgId,
                Payload.of(body, schemas));
        return Responses.accepted(ORGS + "/" + invitation.orgId() + "/invitations/" + invitation.id(), invitation);
    }

    @GetMapping(ORGS + "/{orgId}/members/{userId}")
    ResponseEntity<byte[]> member(HttpServletRequest request, @PathVariable String orgId, @PathVariable String userId) {
        return Responses.ok(members.get(RequestContext.caller(request), orgId, userId));
    }

    @PatchMapping(ORGS + "/{orgId}/members/{userId}")
    ResponseEntity<byte[]> changeRole(HttpServletRequest request, @PathVariable String orgId,
                                      @PathVariable String userId,
                                      @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                      @RequestBody(required = false) byte[] body) {
        return Responses.ok(members.changeRole(RequestContext.caller(request), orgId, userId, ifMatch,
                Payload.of(body, schemas)));
    }

    @DeleteMapping(ORGS + "/{orgId}/members/{userId}")
    ResponseEntity<byte[]> removeMember(HttpServletRequest request, @PathVariable String orgId,
                                        @PathVariable String userId,
                                        @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        members.remove(RequestContext.caller(request), orgId, userId, ifMatch);
        return Responses.noContent();
    }
}
