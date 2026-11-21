package dev.aforo.web.api;

import dev.aforo.application.AuditService;
import dev.aforo.application.CalendarService;
import dev.aforo.application.view.Views;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Audit trail, calendar tokens and the iCal feed. */
@RestController
public class AuditCalendarController {

    private static final String ORG = "/api/v1/orgs/{orgId}";

    private final AuditService audit;
    private final CalendarService calendar;

    AuditCalendarController(AuditService audit, CalendarService calendar) {
        this.audit = audit;
        this.calendar = calendar;
    }

    @GetMapping(ORG + "/audit")
    ResponseEntity<byte[]> audit(HttpServletRequest request, @PathVariable String orgId,
                                 @RequestParam(required = false) String limit,
                                 @RequestParam(required = false) String cursor,
                                 @RequestParam(required = false) String resourceType,
                                 @RequestParam(required = false) String resourceId) {
        return Responses.ok(audit.list(RequestContext.caller(request), orgId, limit, cursor, resourceType, resourceId));
    }

    @PostMapping(ORG + "/calendar-tokens")
    ResponseEntity<byte[]> createToken(HttpServletRequest request, @PathVariable String orgId) {
        Views.CalendarToken token = calendar.create(RequestContext.caller(request), orgId);
        return Responses.createdNoStore("/api/v1/orgs/" + orgId + "/calendar-tokens/" + token.id(), null, token);
    }

    @DeleteMapping(ORG + "/calendar-tokens/{tokenId}")
    ResponseEntity<byte[]> revokeToken(HttpServletRequest request, @PathVariable String orgId,
                                       @PathVariable String tokenId) {
        calendar.revoke(RequestContext.caller(request), orgId, tokenId);
        return Responses.noContent();
    }

    @GetMapping(ORG + "/calendar.ics")
    ResponseEntity<byte[]> feed(HttpServletRequest request, @PathVariable String orgId) {
        String token = queryValue(request.getQueryString(), "token");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/calendar; charset=utf-8")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(calendar.feed(orgId, token).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads one query parameter without the container parser, which rejects malformed pairs:
     * the feed documents only 200 and 404, and a broken query simply carries no valid token.
     *
     * @param query raw query string or null
     * @param name  parameter name
     * @return the decoded value or null
     */
    static String queryValue(String query, String name) {
        if (query == null) {
            return null;
        }
        for (String pair : query.split("&")) {
            if (pair.startsWith(name + "=")) {
                try {
                    return URLDecoder.decode(pair.substring(name.length() + 1), StandardCharsets.UTF_8);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        }
        return null;
    }
}
