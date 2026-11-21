package dev.aforo.application;

import dev.aforo.application.model.CalendarTokenEntity;
import dev.aforo.application.model.EventEntity;
import dev.aforo.application.model.VenueEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.CalendarTokenRepository;
import dev.aforo.application.port.VenueRepository;
import dev.aforo.application.view.Views;
import dev.aforo.domain.EventStatus;
import jakarta.persistence.EntityManager;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Calendar tokens (owner) and the public iCal feed authenticated by the token (RN-13). */
@Service
public class CalendarService {

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);

    private final CalendarTokenRepository tokens;
    private final VenueRepository venues;
    private final EntityManager em;
    private final TenantAccess access;
    private final CalendarTokens signer;
    private final AuditLog audit;
    private final BusinessClock clock;

    CalendarService(CalendarTokenRepository tokens, VenueRepository venues, EntityManager em, TenantAccess access,
                    CalendarTokens signer, AuditLog audit, BusinessClock clock) {
        this.tokens = tokens;
        this.venues = venues;
        this.em = em;
        this.access = access;
        this.signer = signer;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * @param caller caller
     * @param orgId  raw organization id
     * @return the token, shown once
     */
    @Transactional
    public Views.CalendarToken create(Caller caller, String orgId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        CalendarTokenEntity token = tokens.save(new CalendarTokenEntity(UUID.randomUUID(), tenant.orgId(),
                caller.userId(), clock.now()));
        audit.record(tenant.orgId(), caller.userId(), "calendar_token.create", "calendar_token", token.getId(), null,
                Views.CalendarTokenRecord.of(token), caller.traceId());
        String value = signer.issue(token.getId(), tenant.orgId());
        return new Views.CalendarToken(token.getId(), value,
                "/api/v1/orgs/" + tenant.orgId() + "/calendar.ics?token=" + value, Wire.time(token.getCreatedAt()));
    }

    /**
     * Revokes a token (tokens are immutable: no If-Match). Idempotent (RN-13, spec 1.1 #16): an
     * already revoked token answers 204 with no second audit entry; an unknown token or one of
     * another organization is 404. Tokens belong to the organization, so any owner revokes any of
     * them (spec 2.0.0 erratum to #16). The row lock makes concurrent revokes audit once.
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param tokenId raw token id
     */
    @Transactional
    public void revoke(Caller caller, String orgId, String tokenId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        CalendarTokenEntity token = tokens.lockByIdAndOrgId(TenantAccess.id(tokenId), tenant.orgId())
                .orElseThrow(TenantAccess::notFound);
        tenant.requireOwner();
        if (token.getRevokedAt() != null) {
            return;
        }
        Views.CalendarTokenRecord before = Views.CalendarTokenRecord.of(token);
        token.revoke(clock.now());
        audit.record(tenant.orgId(), caller.userId(), "calendar_token.revoke", "calendar_token", token.getId(), before,
                Views.CalendarTokenRecord.of(token), caller.traceId());
    }

    /**
     * The organization's events stored as {@code published} (wire published or finished).
     *
     * @param orgIdRaw raw organization id
     * @param token    feed token
     * @return the iCalendar document ({@code 404} for an invalid, foreign or revoked token)
     */
    @Transactional(readOnly = true)
    public String feed(String orgIdRaw, String token) {
        UUID orgId = TenantAccess.id(orgIdRaw);
        UUID tokenId = signer.verify(token, orgId).orElseThrow(TenantAccess::notFound);
        tokens.findByIdAndOrgId(tokenId, orgId).filter(t -> t.getRevokedAt() == null)
                .orElseThrow(TenantAccess::notFound);
        List<EventEntity> events = em.createQuery(
                        "select e from EventEntity e where e.orgId = :orgId and e.status = :status order by e.start, e.seq",
                        EventEntity.class)
                .setParameter("orgId", orgId).setParameter("status", EventStatus.PUBLISHED).getResultList();
        Map<UUID, VenueEntity> venueById = venues.findAllById(events.stream().map(EventEntity::getVenueId).distinct()
                .toList()).stream().collect(Collectors.toMap(VenueEntity::getId, Function.identity()));
        String stamp = UTC.format(clock.now());
        StringBuilder ics = new StringBuilder();
        line(ics, "BEGIN:VCALENDAR");
        line(ics, "VERSION:2.0");
        line(ics, "PRODID:-//Aforo//Aforo API 1.0//EN");
        line(ics, "CALSCALE:GREGORIAN");
        for (EventEntity event : events) {
            VenueEntity venue = venueById.get(event.getVenueId());
            line(ics, "BEGIN:VEVENT");
            line(ics, "UID:" + event.getId() + "@aforo");
            line(ics, "DTSTAMP:" + stamp);
            // UTC with no TZID and no VTIMEZONE (RN-13, spec 1.1 #15): right across DST changes.
            line(ics, "DTSTART:" + UTC.format(event.getStart()));
            line(ics, "DTEND:" + UTC.format(event.getEnd()));
            line(ics, "SUMMARY:" + escape(event.getTitle()));
            if (event.getDescription() != null) {
                line(ics, "DESCRIPTION:" + escape(event.getDescription()));
            }
            line(ics, "LOCATION:" + escape(venue.getName()));
            line(ics, "END:VEVENT");
        }
        line(ics, "END:VCALENDAR");
        return ics.toString();
    }

    /** RFC 5545 §3.3.11 text escaping. */
    static String escape(String text) {
        return text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n")
                .replace("\n", "\\n").replace("\r", "\\n");
    }

    /** Appends a content line folded at 75 octets (RFC 5545 §3.1). */
    static void line(StringBuilder out, String content) {
        byte[] bytes = content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length <= 75) {
            out.append(content).append("\r\n");
            return;
        }
        int octets = 0;
        int limit = 75;
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < content.length(); ) {
            int cp = content.codePointAt(i);
            int size = new String(Character.toChars(cp)).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (octets + size > limit) {
                out.append(current).append("\r\n ");
                current.setLength(0);
                octets = 0;
                limit = 74;
            }
            current.appendCodePoint(cp);
            octets += size;
            i += Character.charCount(cp);
        }
        out.append(current).append("\r\n");
    }
}
