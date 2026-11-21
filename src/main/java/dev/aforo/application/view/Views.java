package dev.aforo.application.view;

import dev.aforo.application.Wire;
import dev.aforo.application.model.EventEntity;
import dev.aforo.application.model.MembershipEntity;
import dev.aforo.application.model.OrganizationEntity;
import dev.aforo.application.model.UserEntity;
import dev.aforo.application.model.VenueEntity;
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

    /** One user of {@code TestUsersResponse}. */
    public record TestUser(UUID id, String email, String accessToken) {
    }

    /** {@code TestUsersResponse}. */
    public record TestUsers(List<TestUser> users) {
    }
}
