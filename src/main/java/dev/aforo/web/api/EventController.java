package dev.aforo.web.api;

import dev.aforo.application.EventService;
import dev.aforo.application.Json;
import dev.aforo.application.Payload;
import dev.aforo.application.Preconditions;
import dev.aforo.application.port.SchemaValidator;
import dev.aforo.application.view.Views;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Events, their transitions and availability. */
@RestController
public class EventController {

    private static final String EVENTS = "/api/v1/orgs/{orgId}/events";
    private static final String EVENT = EVENTS + "/{eventId}";

    private final EventService events;
    private final SchemaValidator schemas;

    EventController(EventService events, SchemaValidator schemas) {
        this.events = events;
        this.schemas = schemas;
    }

    @GetMapping(EVENTS)
    ResponseEntity<byte[]> list(HttpServletRequest request, @PathVariable String orgId,
                                @RequestParam(required = false) String limit,
                                @RequestParam(required = false) String cursor,
                                @RequestParam(required = false) String from,
                                @RequestParam(required = false) String to,
                                @RequestParam(required = false) String venueId,
                                @RequestParam(required = false) String q,
                                @RequestParam(required = false) String status) {
        return Responses.ok(events.list(RequestContext.caller(request), orgId,
                new EventService.ListParams(limit, cursor, from, to, venueId, q, status)));
    }

    @PostMapping(EVENTS)
    ResponseEntity<byte[]> create(HttpServletRequest request, @PathVariable String orgId,
                                  @RequestBody(required = false) byte[] body) {
        Views.Tagged<Views.Event> created = events.create(RequestContext.caller(request), orgId,
                Payload.of(body, schemas));
        return Responses.created("/api/v1/orgs/" + created.body().orgId() + "/events/" + created.body().id(), created);
    }

    @GetMapping(EVENT)
    ResponseEntity<byte[]> get(HttpServletRequest request, @PathVariable String orgId, @PathVariable String eventId) {
        return Responses.ok(events.get(RequestContext.caller(request), orgId, eventId));
    }

    @PatchMapping(EVENT)
    ResponseEntity<byte[]> update(HttpServletRequest request, @PathVariable String orgId,
                                  @PathVariable String eventId,
                                  @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                  @RequestBody(required = false) byte[] body) {
        return Responses.ok(events.update(RequestContext.caller(request), orgId, eventId, ifMatch,
                Payload.of(body, schemas)));
    }

    @PostMapping(EVENT + "/publish")
    ResponseEntity<byte[]> publish(HttpServletRequest request, @PathVariable String orgId,
                                   @PathVariable String eventId) {
        return Responses.ok(events.publish(RequestContext.caller(request), orgId, eventId));
    }

    @PostMapping(EVENT + "/cancel")
    ResponseEntity<byte[]> cancel(HttpServletRequest request, @PathVariable String orgId,
                                  @PathVariable String eventId) {
        return Responses.ok(events.cancel(RequestContext.caller(request), orgId, eventId));
    }

    @GetMapping(EVENT + "/availability")
    ResponseEntity<byte[]> availability(HttpServletRequest request, @PathVariable String orgId,
                                        @PathVariable String eventId,
                                        @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        Views.Availability availability = events.availability(RequestContext.caller(request), orgId, eventId,
                ifNoneMatch);
        String etag = availability.etag();
        if (Preconditions.notModified(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(CacheControl.noCache()).build();
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(CacheControl.noCache())
                .contentType(MediaType.APPLICATION_JSON).body(Json.bytes(availability));
    }
}
