package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.EventEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.EventHooks;
import dev.aforo.application.port.EventRepository;
import dev.aforo.application.port.VenueRepository;
import dev.aforo.application.view.Views;
import dev.aforo.application.view.Views.Counters;
import dev.aforo.application.view.Views.Tagged;
import dev.aforo.domain.EventRules;
import dev.aforo.domain.EventStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Events: list with filters, create (draft), get, patch (RN-09), publish (RN-01), cancel (RN-10)
 * and availability. Every write takes the event row lock first ({@code SELECT ... FOR UPDATE}).
 */
@Service
public class EventService {

    private static final int DEFAULT_CANCELLATION_WINDOW = 120;

    private final EventRepository events;
    private final VenueRepository venues;
    private final EventQueries queries;
    private final EventCounters counters;
    private final TenantAccess access;
    private final Cursors cursors;
    private final AuditLog audit;
    private final EventHooks hooks;
    private final BusinessClock clock;

    EventService(EventRepository events, VenueRepository venues, EventQueries queries, EventCounters counters,
                 TenantAccess access, Cursors cursors, AuditLog audit, EventHooks hooks, BusinessClock clock) {
        this.events = events;
        this.venues = venues;
        this.queries = queries;
        this.counters = counters;
        this.access = access;
        this.cursors = cursors;
        this.audit = audit;
        this.hooks = hooks;
        this.clock = clock;
    }

    /**
     * Raw query parameters of {@code GET /events}.
     *
     * @param limit   limit
     * @param cursor  cursor
     * @param from    from
     * @param to      to
     * @param venueId venue id
     * @param q       title substring
     * @param status  wire status
     */
    public record ListParams(String limit, String cursor, String from, String to, String venueId, String q,
                             String status) {
    }

    /**
     * Sorted by {@code start}, then creation order. Members never see drafts.
     *
     * @param caller caller
     * @param orgId  raw organization id
     * @param params raw parameters
     * @return a page
     */
    @Transactional(readOnly = true)
    public Page<Views.Event> list(Caller caller, String orgId, ListParams params) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        String scope = "events:" + tenant.orgId();
        PageRequest page = cursors.parse(params.limit(), params.cursor(), scope);
        Instant from = params.from() == null ? null
                : Wire.parseTime(params.from()).orElseThrow(() -> ApiException.malformedParameter("from"));
        Instant to = params.to() == null ? null
                : Wire.parseTime(params.to()).orElseThrow(() -> ApiException.malformedParameter("to"));
        UUID venueId = params.venueId() == null ? null
                : Wire.parseUuid(params.venueId()).orElseThrow(() -> ApiException.malformedParameter("venueId"));
        if (params.q() != null && (params.q().isEmpty() || params.q().length() > 100)) {
            throw ApiException.malformedParameter("q");
        }
        EventStatus status = params.status() == null ? null
                : EventStatus.fromWire(params.status()).orElseThrow(() -> ApiException.malformedParameter("status"));
        Instant now = clock.now();
        EventQueries.Filter filter = new EventQueries.Filter(from, to, venueId, params.q(), status, tenant.staffOrOwner());
        Instant afterStart = page.first() ? null : Instant.ofEpochMilli(Long.parseLong(page.after().get(0)));
        List<EventEntity> rows = queries.page(tenant.orgId(), filter, now, afterStart, page.afterLong(1),
                page.limit() + 1);
        Page<EventEntity> slice = cursors.page(rows, page.limit(),
                e -> new Object[] {e.getStart().toEpochMilli(), e.getSeq()}, scope);
        Map<UUID, Counters> byEvent = counters.of(slice.data().stream().map(EventEntity::getId).toList());
        return new Page<>(slice.data().stream()
                .map(e -> Views.Event.of(e, byEvent.getOrDefault(e.getId(), Counters.NONE), now)).toList(),
                slice.nextCursor());
    }

    /**
     * Owner creates a draft; {@code start} must be in the future and before {@code end}.
     *
     * @param caller caller
     * @param orgId  raw organization id
     * @param body   request body
     * @return the event and its ETag
     */
    @Transactional
    public Tagged<Views.Event> create(Caller caller, String orgId, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        JsonNode json = body.read("EventCreate");
        Instant now = clock.now();
        UUID venueId = UUID.fromString(json.get("venueId").asText());
        if (venues.findByIdAndOrgId(venueId, tenant.orgId()).isEmpty()) {
            throw ApiException.invalidField("/venueId", "Unknown venue of this organization",
                    "Sede desconocida en esta organización");
        }
        EventEntity.Details details = new EventEntity.Details(json.get("title").asText(), text(json, "description"),
                time(json, "start"), time(json, "end"), json.get("capacity").asInt(),
                json.has("waitlistEnabled") && json.get("waitlistEnabled").asBoolean(),
                json.has("cancellationWindowMinutes") ? json.get("cancellationWindowMinutes").asInt()
                        : DEFAULT_CANCELLATION_WINDOW);
        if (!details.start().isAfter(now)) {
            throw ApiException.invalidField("/start", "Must be in the future", "Debe estar en el futuro");
        }
        requireStartBeforeEnd(details);
        EventEntity event = events.save(new EventEntity(UUID.randomUUID(), tenant.orgId(), venueId, details, now));
        Views.Event view = Views.Event.of(event, Counters.NONE, now);
        audit.record(tenant.orgId(), caller.userId(), "event.create", "event", event.getId(), null, view,
                caller.traceId());
        return new Tagged<>(view, etag(event));
    }

    /**
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @return the event and its ETag (drafts are {@code 404} for members)
     */
    @Transactional(readOnly = true)
    public Tagged<Views.Event> get(Caller caller, String orgId, String eventId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        EventEntity event = access.visibleEvent(tenant, eventId);
        return new Tagged<>(Views.Event.of(event, counters.of(event.getId()), clock.now()), etag(event));
    }

    /**
     * RN-09 patch: 404, 403, 400, 422 (schema, then merged {@code start < end}), 428/412, 409
     * ({@code event-not-editable}, {@code capacity-below-taken}).
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @param ifMatch raw If-Match
     * @param body    request body
     * @return the event and its new ETag
     */
    @Transactional
    public Tagged<Views.Event> update(Caller caller, String orgId, String eventId, String ifMatch, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        EventEntity event = lock(tenant, eventId);
        access.requireVisible(tenant, event);
        tenant.requireOwner();
        Preconditions.checkHeaderShape("If-Match", ifMatch);
        JsonNode json = body.read("EventUpdate");
        EventEntity.Details current = event.details();
        EventEntity.Details next = new EventEntity.Details(
                json.has("title") ? json.get("title").asText() : current.title(),
                json.has("description") ? text(json, "description") : current.description(),
                json.has("start") ? time(json, "start") : current.start(),
                json.has("end") ? time(json, "end") : current.end(),
                json.has("capacity") ? json.get("capacity").asInt() : current.capacity(),
                json.has("waitlistEnabled") ? json.get("waitlistEnabled").asBoolean() : current.waitlistEnabled(),
                json.has("cancellationWindowMinutes") ? json.get("cancellationWindowMinutes").asInt()
                        : current.cancellationWindowMinutes());
        requireStartBeforeEnd(next);
        Preconditions.requireIfMatch(ifMatch, etag(event));
        Instant now = clock.now();
        if (!EventRules.isEditable(event.wireStatus(now))) {
            throw ApiException.of(ProblemCode.EVENT_NOT_EDITABLE);
        }
        Counters taken = counters.of(event.getId());
        if (next.capacity() < taken.seatsTaken()) {
            throw ApiException.of(ProblemCode.CAPACITY_BELOW_TAKEN);
        }
        Views.Event before = Views.Event.of(event, taken, now);
        if (event.update(next, now)) {
            audit.record(tenant.orgId(), caller.userId(), "event.update", "event", event.getId(), before,
                    Views.Event.of(event, taken, now), caller.traceId());
            events.flush();
            hooks.afterUpdate(event, current.capacity(), caller.traceId());
        }
        return new Tagged<>(Views.Event.of(event, counters.of(event.getId()), now), etag(event));
    }

    /**
     * Owner publishes a draft whose start is in the future ({@code 409 invalid-transition}).
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @return the event and its new ETag
     */
    @Transactional
    public Tagged<Views.Event> publish(Caller caller, String orgId, String eventId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        EventEntity event = lock(tenant, eventId);
        access.requireVisible(tenant, event);
        tenant.requireOwner();
        Instant now = clock.now();
        if (!EventRules.canPublish(event.wireStatus(now), event.getStart(), now)) {
            throw ApiException.of(ProblemCode.INVALID_TRANSITION);
        }
        Counters taken = counters.of(event.getId());
        Views.Event before = Views.Event.of(event, taken, now);
        event.transition(EventStatus.PUBLISHED, now);
        Views.Event after = Views.Event.of(event, taken, now);
        audit.record(tenant.orgId(), caller.userId(), "event.publish", "event", event.getId(), before, after,
                caller.traceId());
        return new Tagged<>(after, etag(event));
    }

    /**
     * Owner cancels a draft or published event; the booking cascade (RN-10) runs in
     * {@link EventHooks#afterCancel} inside the same transaction.
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @return the event and its new ETag
     */
    @Transactional
    public Tagged<Views.Event> cancel(Caller caller, String orgId, String eventId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        EventEntity event = lock(tenant, eventId);
        access.requireVisible(tenant, event);
        tenant.requireOwner();
        Instant now = clock.now();
        if (!EventRules.canCancel(event.wireStatus(now))) {
            throw ApiException.of(ProblemCode.INVALID_TRANSITION);
        }
        Views.Event before = Views.Event.of(event, counters.of(event.getId()), now);
        event.transition(EventStatus.CANCELLED, now);
        events.flush();
        hooks.afterCancel(event, caller.userId(), caller.traceId());
        Views.Event after = Views.Event.of(event, counters.of(event.getId()), now);
        audit.record(tenant.orgId(), caller.userId(), "event.cancel", "event", event.getId(), before, after,
                caller.traceId());
        return new Tagged<>(after, etag(event));
    }

    /**
     * Seat availability with its own ETag (spec §3.4).
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @param ifNoneMatch raw If-None-Match (400 phase only; the 304 decision is the caller's)
     * @return the availability
     */
    @Transactional(readOnly = true)
    public Views.Availability availability(Caller caller, String orgId, String eventId, String ifNoneMatch) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        EventEntity event = access.visibleEvent(tenant, eventId);
        Preconditions.checkHeaderShape("If-None-Match", ifNoneMatch);
        return Views.Availability.of(event, counters.of(event.getId()), clock.now());
    }

    private EventEntity lock(TenantAccess.Tenant tenant, String eventId) {
        return events.lockByIdAndOrgId(TenantAccess.id(eventId), tenant.orgId()).orElseThrow(TenantAccess::notFound);
    }

    private static void requireStartBeforeEnd(EventEntity.Details details) {
        if (!details.start().isBefore(details.end())) {
            throw ApiException.invalidField("/start", "Must be before end", "Debe ser anterior al fin");
        }
    }

    private static String etag(EventEntity event) {
        return Wire.etag(event.getId(), event.getVersion());
    }

    private static Instant time(JsonNode json, String field) {
        return Wire.parseTime(json.get(field).asText())
                .orElseThrow(() -> ApiException.invalidField("/" + field, "Invalid date-time", "Fecha y hora no válida"));
    }

    private static String text(JsonNode json, String field) {
        JsonNode value = json.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
