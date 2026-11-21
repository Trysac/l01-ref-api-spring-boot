package dev.aforo.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** Wire helpers shared by the use cases: timestamps, ids, hashes and ETags. */
public final class Wire {

    private Wire() {
    }

    /**
     * @param instant an instant
     * @return UTC RFC 3339 with {@code Z} (spec §3.8), or null
     */
    public static String time(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_INSTANT.format(instant);
    }

    /**
     * Parses an RFC 3339 date-time with an explicit offset.
     *
     * @param value text
     * @return the instant, empty when invalid
     */
    public static Optional<Instant> parseTime(String value) {
        if (value == null || value.length() < 20) {
            return Optional.empty();
        }
        try {
            return Optional.of(OffsetDateTime.parse(value).toInstant());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /**
     * Parses a canonical UUID (8-4-4-4-12 hex digits).
     *
     * @param value text
     * @return the UUID, empty when invalid
     */
    public static Optional<UUID> parseUuid(String value) {
        if (value == null || value.length() != 36) {
            return Optional.empty();
        }
        try {
            UUID uuid = UUID.fromString(value);
            return uuid.toString().equalsIgnoreCase(value) ? Optional.of(uuid) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * @param text text
     * @return lower-case hex SHA-256
     */
    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param bytes bytes
     * @return lower-case hex SHA-256
     */
    public static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Strong ETag of a versioned resource: derived only from id and version (spec §3.4).
     *
     * @param id      resource id
     * @param version resource version
     * @return quoted ETag
     */
    public static String etag(UUID id, int version) {
        return quoted(sha256Hex(id + ":" + version).substring(0, 16));
    }

    /**
     * ETag of any tuple of values (availability).
     *
     * @param parts values
     * @return quoted ETag
     */
    public static String etagOf(Object... parts) {
        StringBuilder sb = new StringBuilder();
        for (Object part : parts) {
            sb.append(part).append(':');
        }
        return quoted(sha256Hex(sb.toString()).substring(0, 16));
    }

    private static String quoted(String value) {
        return "\"" + value + "\"";
    }
}
