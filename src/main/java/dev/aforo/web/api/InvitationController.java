package dev.aforo.web.api;

import dev.aforo.application.InvitationService;
import dev.aforo.application.view.Views;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Invitations (RN-15): owner listing and revocation, the invitee's listing and acceptance. */
@RestController
public class InvitationController {

    private static final String INVITATIONS = "/api/v1/orgs/{orgId}/invitations";
    private static final String MINE = "/api/v1/me/invitations";

    private final InvitationService invitations;

    InvitationController(InvitationService invitations) {
        this.invitations = invitations;
    }

    @GetMapping(INVITATIONS)
    ResponseEntity<byte[]> list(HttpServletRequest request, @PathVariable String orgId,
                                @RequestParam(required = false) String limit,
                                @RequestParam(required = false) String cursor,
                                @RequestParam(required = false) String status) {
        return Responses.ok(invitations.list(RequestContext.caller(request), orgId, limit, cursor, status));
    }

    @DeleteMapping(INVITATIONS + "/{invitationId}")
    ResponseEntity<byte[]> revoke(HttpServletRequest request, @PathVariable String orgId,
                                  @PathVariable String invitationId) {
        invitations.revoke(RequestContext.caller(request), orgId, invitationId);
        return Responses.noContent();
    }

    @GetMapping(MINE)
    ResponseEntity<byte[]> mine(HttpServletRequest request, @RequestParam(required = false) String limit,
                                @RequestParam(required = false) String cursor) {
        return Responses.ok(invitations.mine(RequestContext.caller(request), limit, cursor));
    }

    @PostMapping(MINE + "/{invitationId}/accept")
    ResponseEntity<byte[]> accept(HttpServletRequest request, @PathVariable String invitationId) {
        Views.Tagged<Views.Membership> membership = invitations.accept(RequestContext.caller(request), invitationId);
        return Responses.created("/api/v1/orgs/" + membership.body().orgId() + "/members/"
                + membership.body().userId(), membership);
    }
}
