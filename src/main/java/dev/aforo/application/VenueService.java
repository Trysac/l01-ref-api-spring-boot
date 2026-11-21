package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.VenueEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.VenueRepository;
import dev.aforo.application.view.Views;
import dev.aforo.application.view.Views.Tagged;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Venues: list and get (any member), create and patch (owner, {@code If-Match}). */
@Service
public class VenueService {

    private final VenueRepository venues;
    private final TenantAccess access;
    private final Cursors cursors;
    private final AuditLog audit;
    private final BusinessClock clock;

    VenueService(VenueRepository venues, TenantAccess access, Cursors cursors, AuditLog audit, BusinessClock clock) {
        this.venues = venues;
        this.access = access;
        this.cursors = cursors;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * @param caller caller
     * @param orgId  raw organization id
     * @param limit  raw limit
     * @param cursor raw cursor
     * @return venues by creation order
     */
    @Transactional(readOnly = true)
    public Page<Views.Venue> list(Caller caller, String orgId, String limit, String cursor) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        String scope = "venues:" + tenant.orgId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        var rows = venues.page(tenant.orgId(), page.afterLong(0), Limit.of(page.limit() + 1));
        Page<VenueEntity> slice = cursors.page(rows, page.limit(), v -> new Object[] {v.getSeq()}, scope);
        return new Page<>(slice.data().stream().map(Views.Venue::of).toList(), slice.nextCursor());
    }

    /**
     * @param caller caller
     * @param orgId  raw organization id
     * @param body   request body
     * @return the venue and its ETag
     */
    @Transactional
    public Tagged<Views.Venue> create(Caller caller, String orgId, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        JsonNode json = body.read("VenueCreate");
        String timezone = zone(json.get("timezone").asText());
        VenueEntity venue = venues.save(new VenueEntity(UUID.randomUUID(), tenant.orgId(), json.get("name").asText(),
                text(json, "address"), timezone, clock.now()));
        Views.Venue view = Views.Venue.of(venue);
        audit.record(tenant.orgId(), caller.userId(), "venue.create", "venue", venue.getId(), null, view,
                caller.traceId());
        return new Tagged<>(view, Wire.etag(venue.getId(), venue.getVersion()));
    }

    /**
     * @param caller  caller
     * @param orgId   raw organization id
     * @param venueId raw venue id
     * @return the venue and its ETag
     */
    @Transactional(readOnly = true)
    public Tagged<Views.Venue> get(Caller caller, String orgId, String venueId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        VenueEntity venue = venues.findByIdAndOrgId(TenantAccess.id(venueId), tenant.orgId())
                .orElseThrow(TenantAccess::notFound);
        return new Tagged<>(Views.Venue.of(venue), Wire.etag(venue.getId(), venue.getVersion()));
    }

    /**
     * @param caller  caller
     * @param orgId   raw organization id
     * @param venueId raw venue id
     * @param ifMatch raw If-Match
     * @param body    request body
     * @return the venue and its new ETag
     */
    @Transactional
    public Tagged<Views.Venue> update(Caller caller, String orgId, String venueId, String ifMatch, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        UUID id = TenantAccess.id(venueId);
        VenueEntity venue = venues.lockByIdAndOrgId(id, tenant.orgId()).orElseThrow(TenantAccess::notFound);
        tenant.requireOwner();
        Preconditions.checkHeaderShape("If-Match", ifMatch);
        JsonNode json = body.read("VenueUpdate");
        String timezone = json.has("timezone") ? zone(json.get("timezone").asText()) : null;
        Preconditions.requireIfMatch(ifMatch, Wire.etag(venue.getId(), venue.getVersion()));
        Views.Venue before = Views.Venue.of(venue);
        boolean changed = venue.update(
                json.has("name") ? json.get("name").asText() : venue.getName(),
                json.has("address") ? text(json, "address") : venue.getAddress(),
                timezone != null ? timezone : venue.getTimezone(), clock.now());
        Views.Venue after = Views.Venue.of(venue);
        if (changed) {
            audit.record(tenant.orgId(), caller.userId(), "venue.update", "venue", venue.getId(), before, after,
                    caller.traceId());
        }
        return new Tagged<>(after, Wire.etag(venue.getId(), venue.getVersion()));
    }

    private static String zone(String value) {
        try {
            ZoneId zone = ZoneId.of(value);
            if (!zone.getId().equals(value)) {
                throw new DateTimeException(value);
            }
            return value;
        } catch (DateTimeException e) {
            throw ApiException.invalidField("/timezone", "Unknown IANA time zone", "Zona horaria IANA desconocida");
        }
    }

    private static String text(JsonNode json, String field) {
        JsonNode value = json.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
