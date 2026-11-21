package dev.aforo.application.view;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Json;
import dev.aforo.application.Wire;
import dev.aforo.application.model.AuditEntryEntity;
import dev.aforo.application.model.BookingEntity;
import dev.aforo.application.model.CalendarTokenEntity;
import dev.aforo.application.model.EventEntity;
import dev.aforo.application.model.InvitationEntity;
import dev.aforo.application.model.MembershipEntity;
import dev.aforo.application.model.OrganizationEntity;
import dev.aforo.application.model.UserEntity;
import dev.aforo.application.model.VenueEntity;
import dev.aforo.application.model.WebhookDeliveryEntity;
import dev.aforo.application.model.WebhookSubscriptionEntity;
import dev.aforo.domain.BookingStatus;
import dev.aforo.domain.EventRules;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Wire representations (DTOs as records) of the contract schemas. Field order follows the
 * OpenAPI document; timestamps are RFC 3339 strings with {@code Z}.
 */
public final class Views {

    private Views() {
    }

    /**
     * A body with the strong ETag of the resource it represents.
     *
     * @param body body
     * @param etag quoted ETag
     * @param <T>  body type
     */
    public record Tagged<T>(T body, String etag) {
    }

    /** {@code User}. */
    public record User(UUID id, String email, String displayName, String locale) {
        /**
         * @param u entity
         * @return view
         */
        public static User of(UserEntity u) {
            return new User(u.getId(), u.getEmail(), u.getDisplayName(), u.getLocale());
        }
    }

    /** One membership inside {@code Me}. */
    public record MeMembership(UUID orgId, String role) {
    }

    /** {@code Me}. */
    public record Me(UUID id, String email, String displayName, String locale, List<MeMembership> memberships) {
    }

    /** {@code TokenPair}. */
    public record TokenPair(String accessToken, String refreshToken, String tokenType, int expiresIn, User user) {
    }

    /** {@code Organization}. */
    public record Organization(UUID id, String name, String slug, String locale, String createdAt) {
        /**
         * @param o entity
         * @return view
         */
        public static Organization of(OrganizationEntity o) {
            return new Organization(o.getId(), o.getName(), o.getSlug(), o.getLocale(), Wire.time(o.getCreatedAt()));
        }
    }

    /** {@code Membership}. */
    public record Membership(UUID orgId, UUID userId, String role, String displayName, String email, int version,
                             String createdAt) {
        /**
         * @param m    entity
         * @param user its user
         * @return view
         */
        public static Membership of(MembershipEntity m, UserEntity user) {
            return new Membership(m.getOrgId(), m.getUserId(), m.getRole().wire(), user.getDisplayName(),
                    user.getEmail(), m.getVersion(), Wire.time(m.getCreatedAt()));
        }
    }

    /** {@code Invitation} (RN-15): nothing in it depends on whether the email has an account. */
    public record Invitation(UUID id, UUID orgId, String email, String role, String status, String createdAt,
                             String expiresAt) {
        /**
         * @param i   entity
         * @param now business clock (for the derived {@code expired} status)
         * @return view
         */
        public static Invitation of(InvitationEntity i, Instant now) {
            return new Invitation(i.getId(), i.getOrgId(), i.getEmail(), i.getRole().wire(), i.wireStatus(now),
                    Wire.time(i.getCreatedAt()), Wire.time(i.getExpiresAt()));
        }
    }

    /** {@code MyInvitation}: the invitation plus the organization name, its only extra field. */
    public record MyInvitation(UUID id, UUID orgId, String orgName, String email, String role, String status,
                               String createdAt, String expiresAt) {
        /**
         * @param i       entity
         * @param orgName name of its organization
         * @param now     business clock
         * @return view
         */
        public static MyInvitation of(InvitationEntity i, String orgName, Instant now) {
            return new MyInvitation(i.getId(), i.getOrgId(), orgName, i.getEmail(), i.getRole().wire(),
                    i.wireStatus(now), Wire.time(i.getCreatedAt()), Wire.time(i.getExpiresAt()));
        }
    }

    /** {@code Venue}. */
    public record Venue(UUID id, UUID orgId, String name, String address, String timezone, int version,
                        String createdAt, String updatedAt) {
        /**
         * @param v entity
         * @return view
         */
        public static Venue of(VenueEntity v) {
            return new Venue(v.getId(), v.getOrgId(), v.getName(), v.getAddress(), v.getTimezone(), v.getVersion(),
                    Wire.time(v.getCreatedAt()), Wire.time(v.getUpdatedAt()));
        }
    }

    /**
     * Derived seat counters of an event.
     *
     * @param seatsTaken    seats of confirmed and checked-in bookings
     * @param waitlistTaken seats of waitlisted bookings
     */
    public record Counters(int seatsTaken, int waitlistTaken) {
        /** No bookings. */
        public static final Counters NONE = new Counters(0, 0);
    }

    /** {@code Event}. */
    public record Event(UUID id, UUID orgId, UUID venueId, String title, String description, String start,
                        String end, int capacity, boolean waitlistEnabled, int cancellationWindowMinutes,
                        String status, int seatsTaken, int waitlistTaken, int version, String createdAt,
                        String updatedAt) {
        /**
         * @param e        entity
         * @param counters seat counters
         * @param now      business clock (derives {@code finished})
         * @return view
         */
        public static Event of(EventEntity e, Counters counters, Instant now) {
            return new Event(e.getId(), e.getOrgId(), e.getVenueId(), e.getTitle(), e.getDescription(),
                    Wire.time(e.getStart()), Wire.time(e.getEnd()), e.getCapacity(), e.isWaitlistEnabled(),
                    e.getCancellationWindowMinutes(), e.wireStatus(now).wire(), counters.seatsTaken(),
                    counters.waitlistTaken(), e.getVersion(), Wire.time(e.getCreatedAt()),
                    Wire.time(e.getUpdatedAt()));
        }
    }

    /** {@code Availability}. */
    public record Availability(UUID eventId, String status, int capacity, int seatsTaken, int seatsAvailable,
                               boolean waitlistEnabled, int waitlistCapacity, int waitlistTaken, int version) {
        /**
         * @param e        entity
         * @param counters seat counters
         * @param now      business clock
         * @return view
         */
        public static Availability of(EventEntity e, Counters counters, Instant now) {
            return new Availability(e.getId(), e.wireStatus(now).wire(), e.getCapacity(), counters.seatsTaken(),
                    Math.max(0, e.getCapacity() - counters.seatsTaken()), e.isWaitlistEnabled(),
                    EventRules.waitlistCapacity(e.getCapacity(), e.isWaitlistEnabled()), counters.waitlistTaken(),
                    e.getVersion());
        }

        /** @return the availability ETag over (eventId, version, seatsTaken, waitlistTaken, status) */
        public String etag() {
            return Wire.etagOf("availability", eventId, version, seatsTaken, waitlistTaken, status);
        }
    }

    /** {@code Booking}. */
    public record Booking(UUID id, UUID orgId, UUID eventId, UUID userId, int seats, String status,
                          Integer waitlistPosition, String createdAt, String updatedAt, String cancelledAt,
                          String checkedInAt) {
        /**
         * @param b        entity
         * @param position waitlist position (only for waitlisted bookings)
         * @return view
         */
        public static Booking of(BookingEntity b, Integer position) {
            return new Booking(b.getId(), b.getOrgId(), b.getEventId(), b.getUserId(), b.getSeats(),
                    b.getStatus().wire(), b.getStatus() == BookingStatus.WAITLISTED ? position : null,
                    Wire.time(b.getCreatedAt()), Wire.time(b.getUpdatedAt()), Wire.time(b.getCancelledAt()),
                    Wire.time(b.getCheckedInAt()));
        }
    }

    /** {@code WebhookSubscription}. */
    public record Webhook(UUID id, UUID orgId, String url, List<String> events, String description, boolean active,
                          int version, String createdAt) {
        /**
         * @param w entity
         * @return view (never the secret)
         */
        public static Webhook of(WebhookSubscriptionEntity w) {
            return new Webhook(w.getId(), w.getOrgId(), w.getUrl(), w.eventTypes(), w.getDescription(), w.isActive(),
                    w.getVersion(), Wire.time(w.getCreatedAt()));
        }
    }

    /** {@code WebhookSubscriptionCreated}: the only representation with the secret. */
    public record WebhookCreated(UUID id, UUID orgId, String url, List<String> events, String description,
                                 boolean active, int version, String createdAt, String secret) {
        /**
         * @param w      view
         * @param secret clear signing secret
         * @return view
         */
        public static WebhookCreated of(Webhook w, String secret) {
            return new WebhookCreated(w.id(), w.orgId(), w.url(), w.events(), w.description(), w.active(), w.version(),
                    w.createdAt(), secret);
        }
    }

    /** {@code WebhookDelivery}. */
    public record Delivery(UUID id, UUID webhookId, String eventType, UUID payloadId, String status, int attempts,
                           Integer responseStatus, String lastAttemptAt, String nextAttemptAt, String createdAt) {
        /**
         * @param d entity
         * @return view
         */
        public static Delivery of(WebhookDeliveryEntity d) {
            return new Delivery(d.getId(), d.getWebhookId(), d.getEventType(), d.getPayloadId(), d.getStatus(),
                    d.getAttempts(), d.getResponseStatus(), Wire.time(d.getLastAttemptAt()),
                    Wire.time(d.getNextAttemptAt()), Wire.time(d.getCreatedAt()));
        }
    }

    /** {@code AuditEntry}. */
    public record AuditEntry(UUID id, String at, UUID actorId, String action, String resourceType, UUID resourceId,
                             JsonNode patch, String traceId) {
        /**
         * @param a entity
         * @return view
         */
        public static AuditEntry of(AuditEntryEntity a) {
            return new AuditEntry(a.getId(), Wire.time(a.getAt()), a.getActorId(), a.getAction(), a.getResourceType(),
                    a.getResourceId(), Json.parse(a.getPatch()), a.getTraceId());
        }
    }

    /** {@code CalendarToken}. */
    public record CalendarToken(UUID id, String token, String url, String createdAt) {
    }

    /** Audit representation of a calendar token (the token value is a credential, never audited). */
    public record CalendarTokenRecord(UUID id, UUID orgId, String createdAt, String revokedAt) {
        /**
         * @param t entity
         * @return representation
         */
        public static CalendarTokenRecord of(CalendarTokenEntity t) {
            return new CalendarTokenRecord(t.getId(), t.getOrgId(), Wire.time(t.getCreatedAt()),
                    Wire.time(t.getRevokedAt()));
        }
    }

    /** One user of {@code TestUsersResponse}. */
    public record TestUser(UUID id, String email, String accessToken) {
    }

    /** {@code TestUsersResponse}. */
    public record TestUsers(List<TestUser> users) {
    }
}
