package dev.aforo.infrastructure.persistence;

import dev.aforo.application.port.IdempotencyStore;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Idempotency records in {@code aforo.idempotency_records} (RN-05). The claim is an insert in
 * its own transaction: the primary key (user, key) makes concurrent duplicates wait for the
 * first insert and then see it, so exactly one request processes a key. An in-progress claim
 * holds a short processing lease on the real clock; a claim whose lease ran out (the process
 * died, or recording the outcome failed) is taken over instead of answering
 * {@code idempotency-in-progress} until the record expires 24 h later.
 */
@Component
public class JdbcIdempotencyStore implements IdempotencyStore {

    /** Processing lease of an in-progress claim. */
    public static final Duration LEASE = Duration.ofSeconds(30);

    private static final String TABLE = "aforo.idempotency_records";
    private static final int ATTEMPTS = 3;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNew;
    private final Supplier<Instant> realClock;
    private final Duration lease;

    @Autowired
    JdbcIdempotencyStore(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        this(jdbc, transactions, Instant::now, LEASE);
    }

    JdbcIdempotencyStore(JdbcTemplate jdbc, PlatformTransactionManager transactions, Supplier<Instant> realClock,
                         Duration lease) {
        this.jdbc = jdbc;
        this.requiresNew = new TransactionTemplate(transactions);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.realClock = realClock;
        this.lease = lease;
    }

    private record Row(String hash, String state, Integer status, String body, Instant expiresAt, Instant leaseUntil,
                       String language) {
    }

    @Override
    public Claim claim(UUID userId, UUID key, String requestHash, Instant now, Instant expiresAt) {
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            Instant real = realClock.get();
            Timestamp leaseUntil = Timestamp.from(real.plus(lease).truncatedTo(ChronoUnit.MILLIS));
            try {
                requiresNew.executeWithoutResult(tx -> jdbc.update("insert into " + TABLE
                                + " (user_id, idem_key, request_hash, state, created_at, expires_at, lease_until)"
                                + " values (?, ?, ?, ?, ?, ?, ?)",
                        userId, key, requestHash, "in_progress", Timestamp.from(now), Timestamp.from(expiresAt),
                        leaseUntil));
                return new Claimed();
            } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
                Row row = read(userId, key);
                if (row == null) {
                    continue;
                }
                if (!row.expiresAt().isAfter(now)) {
                    requiresNew.executeWithoutResult(tx -> jdbc.update("delete from " + TABLE
                            + " where user_id = ? and idem_key = ? and expires_at <= ?", userId, key, Timestamp.from(now)));
                    continue;
                }
                Claim decided = decide(row, requestHash);
                if (decided instanceof InProgress progress && progress.sameBody() && row.leaseUntil() != null && !row.leaseUntil().isAfter(real)
                        && takeOver(userId, key, requestHash, row.leaseUntil(), leaseUntil)) {
                    return new Claimed();
                }
                return decided;
            }
        }
        Row row = read(userId, key);
        return row == null ? new InProgress(true) : decide(row, requestHash);
    }

    /** A different body is a mismatch whatever the state; otherwise replay or in progress. */
    private static Claim decide(Row row, String requestHash) {
        boolean same = row.hash().equals(requestHash);
        if ("done".equals(row.state())) {
            return new Recorded(same, row.status(), row.body().getBytes(StandardCharsets.UTF_8), row.language());
        }
        return new InProgress(same);
    }

    private boolean takeOver(UUID userId, UUID key, String requestHash, Instant staleLease, Timestamp newLease) {
        Integer updated = requiresNew.execute(tx -> jdbc.update("update " + TABLE
                        + " set lease_until = ?, request_hash = ? where user_id = ? and idem_key = ?"
                        + " and state = 'in_progress' and lease_until = ?",
                newLease, requestHash, userId, key, Timestamp.from(staleLease)));
        return updated != null && updated == 1;
    }

    @Override
    public void complete(UUID userId, UUID key, int status, byte[] body, String language) {
        jdbc.update("update " + TABLE + " set state = 'done', response_status = ?, response_body = ?,"
                + " response_language = ?, lease_until = null where user_id = ? and idem_key = ?",
                status, new String(body, StandardCharsets.UTF_8), language, userId, key);
    }

    @Override
    public void release(UUID userId, UUID key) {
        requiresNew.executeWithoutResult(tx -> jdbc.update("delete from " + TABLE
                + " where user_id = ? and idem_key = ? and state = 'in_progress'", userId, key));
    }

    private Row read(UUID userId, UUID key) {
        List<Row> rows = jdbc.query("select request_hash, state, response_status, response_body, expires_at, lease_until,"
                        + " response_language"
                        + " from " + TABLE + " where user_id = ? and idem_key = ?",
                (rs, i) -> new Row(rs.getString(1), rs.getString(2), (Integer) rs.getObject(3), rs.getString(4),
                        rs.getTimestamp(5).toInstant(),
                        rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(), rs.getString(7)), userId, key);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
