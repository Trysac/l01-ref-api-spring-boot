package dev.aforo.infrastructure.seed;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.PasswordHasher;
import dev.aforo.application.port.RateLimiter;
import dev.aforo.application.port.SecretCipher;
import dev.aforo.application.port.TestModeOperations;
import dev.aforo.domain.EventRules;
import dev.aforo.domain.EventStatus;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Seed loading, reset and fingerprint with plain JDBC batches (a reset runs before every
 * conformance file, so it must be fast). Rows are inserted in seed order, so the identity
 * {@code seq} columns reproduce the creation order of the seed.
 */
@Component
public class JdbcTestModeOperations implements TestModeOperations {

    /** Schema of every table (JPA uses hibernate.default_schema; JDBC qualifies explicitly). */
    static final String SCHEMA = "aforo.";

    /** Tables in deletion order (children first). */
    static final List<String> TABLES = List.of("webhook_deliveries", "outbox", "audit_entries",
            "idempotency_records", "refresh_tokens", "calendar_tokens", "bookings", "events", "venues",
            "webhook_subscriptions", "memberships", "users", "organizations");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SeedDataSet seed;
    private final PasswordHasher hasher;
    private final SecretCipher cipher;
    private final RateLimiter rateLimiter;
    private final BusinessClock clock;
    private volatile String seedHash;

    JdbcTestModeOperations(JdbcTemplate jdbc, TransactionTemplate tx, SeedDataSet seed, PasswordHasher hasher,
                           SecretCipher cipher, RateLimiter rateLimiter, BusinessClock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.seed = seed;
        this.hasher = hasher;
        this.cipher = cipher;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    @Override
    public void reset() {
        tx.executeWithoutResult(status -> {
            for (String table : TABLES) {
                jdbc.update("delete from " + SCHEMA + table);
            }
            insertSeed();
        });
        rateLimiter.clear();
    }

    /** @return true when there is no organization yet (fresh local-lite database) */
    public boolean isEmpty() {
        Integer count = jdbc.queryForObject("select count(*) from " + SCHEMA + "organizations", Integer.class);
        return count == null || count == 0;
    }

    /** Loads the seed into an empty database. */
    public void loadSeed() {
        tx.executeWithoutResult(status -> insertSeed());
    }

    @Override
    public String seedPasswordHash() {
        String hash = seedHash;
        if (hash == null) {
            synchronized (this) {
                hash = seedHash;
                if (hash == null) {
                    hash = hasher.hash(seed.password());
                    seedHash = hash;
                }
            }
        }
        return hash;
    }

    @Override
    public Map<String, Object> fingerprint() {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("organizations", count("organizations"));
        counts.put("users", count("users"));
        counts.put("memberships", count("memberships"));
        counts.put("venues", count("venues"));
        counts.put("events", count("events"));
        counts.put("bookings", count("bookings"));
        counts.put("webhookSubscriptions", count("webhook_subscriptions"));
        Map<String, Object> checksums = new LinkedHashMap<>();
        checksums.put("seatsTaken", sum("status in ('confirmed', 'checked_in')"));
        checksums.put("waitlistTaken", sum("status = 'waitlisted'"));
        Instant now = clock.now();
        Map<String, Integer> events = new TreeMap<>();
        jdbc.query("select status, ends_at from " + SCHEMA + "events", rs -> {
            EventStatus stored = EventStatus.fromWire(rs.getString(1)).orElseThrow();
            Instant end = rs.getObject(2, OffsetDateTime.class).toInstant();
            events.merge(EventRules.wireStatus(stored, end, now).wire(), 1, Integer::sum);
        });
        checksums.put("eventsByStatus", events);
        Map<String, Integer> bookings = new TreeMap<>();
        jdbc.query("select status, count(*) from " + SCHEMA + "bookings group by status",
                rs -> {
                    bookings.put(rs.getString(1), rs.getInt(2));
                });
        checksums.put("bookingsByStatus", bookings);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("seedVersion", seed.version());
        result.put("counts", counts);
        result.put("checksums", checksums);
        return result;
    }

    private int count(String table) {
        Integer value = jdbc.queryForObject("select count(*) from " + SCHEMA + table, Integer.class);
        return value == null ? 0 : value;
    }

    private int sum(String condition) {
        Integer value = jdbc.queryForObject("select coalesce(sum(seats), 0) from " + SCHEMA + "bookings where " + condition,
                Integer.class);
        return value == null ? 0 : value;
    }

    private void insertSeed() {
        String hash = seedPasswordHash();
        batch("insert into " + SCHEMA + "organizations (id, name, slug, locale, created_at) values (?, ?, ?, ?, ?)",
                seed.list("organizations"), o -> new Object[] {
                    uuid(o, "id"), text(o, "name"), text(o, "slug"), text(o, "locale"), ts(o, "createdAt")});
        OffsetDateTime userCreated = OffsetDateTime.parse(seed.root().path("clock").asText());
        batch("insert into " + SCHEMA + "users (id, email, email_normalized, display_name, locale, password_hash, created_at)"
                + " values (?, ?, ?, ?, ?, ?, ?)", seed.list("users"), u -> new Object[] {
                    uuid(u, "id"), text(u, "email"), text(u, "email").toLowerCase(Locale.ROOT),
                    text(u, "displayName"), text(u, "locale"), hash,
                    u.hasNonNull("createdAt") ? ts(u, "createdAt") : userCreated});
        batch("insert into " + SCHEMA + "memberships (id, org_id, user_id, role, version, created_at, updated_at)"
                + " values (?, ?, ?, ?, ?, ?, ?)", seed.list("memberships"), m -> new Object[] {
                    UUID.nameUUIDFromBytes((text(m, "orgId") + ":" + text(m, "userId")).getBytes(
                            java.nio.charset.StandardCharsets.UTF_8)),
                    uuid(m, "orgId"), uuid(m, "userId"), text(m, "role"), version(m), ts(m, "createdAt"),
                    m.hasNonNull("updatedAt") ? ts(m, "updatedAt") : ts(m, "createdAt")});
        batch("insert into " + SCHEMA + "venues (id, org_id, name, address, timezone, version, created_at, updated_at)"
                + " values (?, ?, ?, ?, ?, ?, ?, ?)", seed.list("venues"), v -> new Object[] {
                    uuid(v, "id"), uuid(v, "orgId"), text(v, "name"), text(v, "address"), text(v, "timezone"),
                    version(v), ts(v, "createdAt"), ts(v, "updatedAt")});
        batch("insert into " + SCHEMA + "events (id, org_id, venue_id, title, description, starts_at, ends_at, capacity,"
                + " waitlist_enabled, cancellation_window_minutes, status, version, created_at, updated_at)"
                + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", seed.list("events"), e -> new Object[] {
                    uuid(e, "id"), uuid(e, "orgId"), uuid(e, "venueId"), text(e, "title"), text(e, "description"),
                    ts(e, "start"), ts(e, "end"), e.path("capacity").asInt(), e.path("waitlistEnabled").asBoolean(),
                    e.path("cancellationWindowMinutes").asInt(120), text(e, "status"), version(e),
                    ts(e, "createdAt"), ts(e, "updatedAt")});
        batch("insert into " + SCHEMA + "bookings (id, org_id, event_id, user_id, seats, status, created_at, updated_at,"
                + " cancelled_at, checked_in_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", seed.list("bookings"),
                b -> new Object[] {
                    uuid(b, "id"), uuid(b, "orgId"), uuid(b, "eventId"), uuid(b, "userId"), b.path("seats").asInt(),
                    text(b, "status"), ts(b, "createdAt"), ts(b, "updatedAt"), ts(b, "cancelledAt"),
                    ts(b, "checkedInAt")});
        batch("insert into " + SCHEMA + "webhook_subscriptions (id, org_id, url, events, description, secret_ciphertext, active,"
                + " version, created_at, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                seed.list("webhookSubscriptions"), w -> {
                    List<String> types = new ArrayList<>();
                    w.path("events").forEach(t -> types.add(t.asText()));
                    return new Object[] {
                        uuid(w, "id"), uuid(w, "orgId"), text(w, "url"), String.join(",", types),
                        text(w, "description"), cipher.encrypt(text(w, "secret")), w.path("active").asBoolean(true),
                        version(w), ts(w, "createdAt"),
                        w.hasNonNull("updatedAt") ? ts(w, "updatedAt") : ts(w, "createdAt")};
                });
    }

    private void batch(String sql, JsonNode rows, Function<JsonNode, Object[]> mapper) {
        List<Object[]> args = new ArrayList<>(rows.size());
        rows.forEach(row -> args.add(mapper.apply(row)));
        if (!args.isEmpty()) {
            jdbc.batchUpdate(sql, args);
        }
    }

    private static UUID uuid(JsonNode node, String field) {
        return UUID.fromString(node.path(field).asText());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static int version(JsonNode node) {
        return node.path("version").asInt(1);
    }

    private static OffsetDateTime ts(JsonNode node, String field) {
        String value = text(node, field);
        return value == null ? null : OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC);
    }
}
