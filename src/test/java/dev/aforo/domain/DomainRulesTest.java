package dev.aforo.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class DomainRulesTest {

    private static final Instant NOW = Instant.parse("2027-03-01T12:00:00Z");

    @Test
    void finishedIsDerivedFromPublishedAndEnd() {
        assertThat(EventRules.wireStatus(EventStatus.PUBLISHED, NOW, NOW)).isEqualTo(EventStatus.FINISHED);
        assertThat(EventRules.wireStatus(EventStatus.PUBLISHED, NOW.plusSeconds(1), NOW)).isEqualTo(EventStatus.PUBLISHED);
        assertThat(EventRules.wireStatus(EventStatus.DRAFT, NOW.minusSeconds(1), NOW)).isEqualTo(EventStatus.DRAFT);
        assertThat(EventRules.wireStatus(EventStatus.CANCELLED, NOW.minusSeconds(1), NOW)).isEqualTo(EventStatus.CANCELLED);
    }

    @Test
    void waitlistCapacityIsHalfRoundedUpWhenEnabled() {
        assertThat(EventRules.waitlistCapacity(20, true)).isEqualTo(10);
        assertThat(EventRules.waitlistCapacity(25, true)).isEqualTo(13);
        assertThat(EventRules.waitlistCapacity(1, true)).isEqualTo(1);
        assertThat(EventRules.waitlistCapacity(25, false)).isZero();
    }

    @Test
    void transitionsAndEditability() {
        assertThat(EventRules.canPublish(EventStatus.DRAFT, NOW.plusSeconds(60), NOW)).isTrue();
        assertThat(EventRules.canPublish(EventStatus.DRAFT, NOW, NOW)).isFalse();
        assertThat(EventRules.canPublish(EventStatus.PUBLISHED, NOW.plusSeconds(60), NOW)).isFalse();
        assertThat(EventRules.canCancel(EventStatus.FINISHED)).isFalse();
        assertThat(EventRules.canCancel(EventStatus.DRAFT)).isTrue();
        assertThat(EventRules.isEditable(EventStatus.CANCELLED)).isFalse();
        assertThat(EventRules.isEditable(EventStatus.PUBLISHED)).isTrue();
        assertThat(EventRules.isBookable(EventStatus.PUBLISHED, NOW.plusSeconds(1), NOW)).isTrue();
        assertThat(EventRules.isBookable(EventStatus.PUBLISHED, NOW, NOW)).isFalse();
    }

    @Test
    void lastOwnerCannotLeave() {
        assertThat(MembershipRules.removesLastOwner(Role.OWNER, Role.STAFF, 1)).isTrue();
        assertThat(MembershipRules.removesLastOwner(Role.OWNER, null, 1)).isTrue();
        assertThat(MembershipRules.removesLastOwner(Role.OWNER, Role.STAFF, 2)).isFalse();
        assertThat(MembershipRules.removesLastOwner(Role.OWNER, Role.OWNER, 1)).isFalse();
        assertThat(MembershipRules.removesLastOwner(Role.MEMBER, null, 1)).isFalse();
    }

    @Test
    void wireValuesRoundTrip() {
        for (BookingStatus status : BookingStatus.values()) {
            assertThat(BookingStatus.fromWire(status.wire())).contains(status);
        }
        assertThat(BookingStatus.CHECKED_IN.takesSeat()).isTrue();
        assertThat(BookingStatus.WAITLISTED.takesSeat()).isFalse();
        assertThat(Role.fromWire("admin")).isEmpty();
        assertThat(EventStatus.fromWire("sold-out")).isEmpty();
    }
}
