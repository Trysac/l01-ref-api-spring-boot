package dev.aforo.application.model;

import dev.aforo.domain.BookingStatus;
import dev.aforo.domain.EventStatus;
import dev.aforo.domain.InvitationStatus;
import dev.aforo.domain.Role;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Stores domain enums with their wire values, so the database reads like the contract. */
public final class WireConverters {

    private WireConverters() {
    }

    /** {@link Role} as {@code owner|staff|member}. */
    @Converter
    public static class RoleConverter implements AttributeConverter<Role, String> {
        @Override
        public String convertToDatabaseColumn(Role value) {
            return value == null ? null : value.wire();
        }

        @Override
        public Role convertToEntityAttribute(String value) {
            return value == null ? null : Role.fromWire(value).orElseThrow();
        }
    }

    /** {@link EventStatus} as {@code draft|published|cancelled}. */
    @Converter
    public static class EventStatusConverter implements AttributeConverter<EventStatus, String> {
        @Override
        public String convertToDatabaseColumn(EventStatus value) {
            return value == null ? null : value.wire();
        }

        @Override
        public EventStatus convertToEntityAttribute(String value) {
            return value == null ? null : EventStatus.fromWire(value).orElseThrow();
        }
    }

    /** {@link BookingStatus} as {@code confirmed|waitlisted|cancelled|checked_in}. */
    @Converter
    public static class BookingStatusConverter implements AttributeConverter<BookingStatus, String> {
        @Override
        public String convertToDatabaseColumn(BookingStatus value) {
            return value == null ? null : value.wire();
        }

        @Override
        public BookingStatus convertToEntityAttribute(String value) {
            return value == null ? null : BookingStatus.fromWire(value).orElseThrow();
        }
    }

    /** {@link InvitationStatus} as its stored value. */
    @Converter
    public static class InvitationStatusConverter implements AttributeConverter<InvitationStatus, String> {
        @Override
        public String convertToDatabaseColumn(InvitationStatus value) {
            return value == null ? null : value.wire();
        }

        @Override
        public InvitationStatus convertToEntityAttribute(String value) {
            return value == null ? null : InvitationStatus.fromWire(value).orElseThrow();
        }
    }
}
