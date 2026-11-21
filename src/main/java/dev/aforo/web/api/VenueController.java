package dev.aforo.web.api;

import dev.aforo.application.Payload;
import dev.aforo.application.VenueService;
import dev.aforo.application.port.SchemaValidator;
import dev.aforo.application.view.Views;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Venues of an organization. */
@RestController
public class VenueController {

    private static final String VENUES = "/api/v1/orgs/{orgId}/venues";

    private final VenueService venues;
    private final SchemaValidator schemas;

    VenueController(VenueService venues, SchemaValidator schemas) {
        this.venues = venues;
        this.schemas = schemas;
    }

    @GetMapping(VENUES)
    ResponseEntity<byte[]> list(HttpServletRequest request, @PathVariable String orgId,
                                @RequestParam(required = false) String limit,
                                @RequestParam(required = false) String cursor) {
        return Responses.ok(venues.list(RequestContext.caller(request), orgId, limit, cursor));
    }

    @PostMapping(VENUES)
    ResponseEntity<byte[]> create(HttpServletRequest request, @PathVariable String orgId,
                                  @RequestBody(required = false) byte[] body) {
        Views.Tagged<Views.Venue> created = venues.create(RequestContext.caller(request), orgId,
                Payload.of(body, schemas));
        return Responses.created("/api/v1/orgs/" + created.body().orgId() + "/venues/" + created.body().id(), created);
    }

    @GetMapping(VENUES + "/{venueId}")
    ResponseEntity<byte[]> get(HttpServletRequest request, @PathVariable String orgId, @PathVariable String venueId) {
        return Responses.ok(venues.get(RequestContext.caller(request), orgId, venueId));
    }

    @PatchMapping(VENUES + "/{venueId}")
    ResponseEntity<byte[]> update(HttpServletRequest request, @PathVariable String orgId,
                                  @PathVariable String venueId,
                                  @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                  @RequestBody(required = false) byte[] body) {
        return Responses.ok(venues.update(RequestContext.caller(request), orgId, venueId, ifMatch,
                Payload.of(body, schemas)));
    }
}
