package dev.aforo.infrastructure.persistence;

import dev.aforo.application.port.IdempotencyStore;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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
 * first insert and then see it, so exactly one request processes a key.
 */
@Component
public class JdbcIdempotencyStore implements IdempotencyStore {

    private static final String TABLE = "aforo.idempotency_records";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNew;

    JdbcIdempotencyStore(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.requiresNew = new TransactionTemplate(transactions);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private record Row(String hash, String state, Integer status, String body, Instant expiresAt) {
    }

    @Override
    public Claim claim(UUID userId, UUID key, String requestHash, Instant now, Instant expiresAt) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                requiresNew.executeWithoutResult(tx -> jdbc.update("insert into " + TABLE
                                + " (user_id, idem_key, request_hash, state, created_at, expires_at) values (?, ?, ?, ?, ?, ?)",
                        userId, key, requestHash, "in_progress", Timestamp.from(now), Timestamp.from(expiresAt)));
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
                boolean same = row.hash().equals(requestHash);
                if ("done".equals(row.state())) {
                    return new Recorded(same, row.status(), row.body().getBytes(StandardCharsets.UTF_8));
                }
                return new InProgress(same);
            }
        }
        return new InProgress(true);
    }

    @Override
    public void complete(UUID userId, UUID key, int status, byte[] body) {
        jdbc.update("update " + TABLE + " set state = 'done', response_status = ?, response_body = ?"
                + " where user_id = ? and idem_key = ?", status, new String(body, StandardCharsets.UTF_8), userId, key);
    }

    @Override
    public void release(UUID userId, UUID key) {
        requiresNew.executeWithoutResult(tx -> jdbc.update("delete from " + TABLE
                + " where user_id = ? and idem_key = ? and state = 'in_progress'", userId, key));
    }

    private Row read(UUID userId, UUID key) {
        List<Row> rows = jdbc.query("select request_hash, state, response_status, response_body, expires_at from "
                        + TABLE + " where user_id = ? and idem_key = ?",
                (rs, i) -> new Row(rs.getString(1), rs.getString(2), (Integer) rs.getObject(3), rs.getString(4),
                        rs.getTimestamp(5).toInstant()), userId, key);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
