package dev.aforo.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import dev.aforo.ApiTestSupport;
import dev.aforo.application.port.IdempotencyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Code review M1 and a1: stale in-progress claims are taken over; a different body is a mismatch. */
class IdempotencyStoreTest extends ApiTestSupport {

    private static final Instant NOW = Instant.parse("2027-03-01T12:00:00Z");
    private static final Instant EXPIRES = NOW.plus(Duration.ofHours(24));

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void aStaleInProgressClaimIsTakenOverByTheSameBody() {
        AtomicReference<Instant> real = new AtomicReference<>(Instant.parse("2026-11-21T10:00:00Z"));
        JdbcIdempotencyStore store = new JdbcIdempotencyStore(jdbc, transactions, real::get, Duration.ofSeconds(30));
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        assertThat(store.claim(user, key, "h1", NOW, EXPIRES)).isInstanceOf(IdempotencyStore.Claimed.class);
        assertThat(store.claim(user, key, "h1", NOW, EXPIRES)).isEqualTo(new IdempotencyStore.InProgress(true));
        real.set(real.get().plusSeconds(31));
        assertThat(store.claim(user, key, "h2", NOW, EXPIRES)).isEqualTo(new IdempotencyStore.InProgress(false));
        assertThat(store.claim(user, key, "h1", NOW, EXPIRES)).isInstanceOf(IdempotencyStore.Claimed.class);
        assertThat(store.claim(user, key, "h1", NOW, EXPIRES)).isEqualTo(new IdempotencyStore.InProgress(true));
        store.complete(user, key, 201, "{}".getBytes(), null);
        real.set(real.get().plusSeconds(120));
        IdempotencyStore.Claim recorded = store.claim(user, key, "h1", NOW, EXPIRES);
        assertThat(recorded).isInstanceOfSatisfying(IdempotencyStore.Recorded.class, r -> {
            assertThat(r.sameBody()).isTrue();
            assertThat(r.status()).isEqualTo(201);
        });
        assertThat(store.claim(user, key, "h3", NOW, EXPIRES))
                .isInstanceOfSatisfying(IdempotencyStore.Recorded.class, r -> assertThat(r.sameBody()).isFalse());
    }

    @Test
    void releasedAndExpiredKeysCanBeClaimedAgain() {
        JdbcIdempotencyStore store = new JdbcIdempotencyStore(jdbc, transactions, Instant::now, Duration.ofSeconds(30));
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        store.claim(user, key, "h1", NOW, EXPIRES);
        store.release(user, key);
        assertThat(store.claim(user, key, "h1", NOW, EXPIRES)).isInstanceOf(IdempotencyStore.Claimed.class);
        store.complete(user, key, 409, "{}".getBytes(), null);
        assertThat(store.claim(user, key, "h1", EXPIRES, EXPIRES.plusSeconds(60)))
                .isInstanceOf(IdempotencyStore.Claimed.class);
    }

    @Test
    void aRecordedProblemKeepsItsLanguage() {
        JdbcIdempotencyStore store = new JdbcIdempotencyStore(jdbc, transactions, Instant::now, Duration.ofSeconds(30));
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        store.claim(user, key, "h1", NOW, EXPIRES);
        store.complete(user, key, 409, "{}".getBytes(), "es");
        IdempotencyStore.Claim replay = store.claim(user, key, "h1", NOW, EXPIRES);
        assertThat(replay).isInstanceOf(IdempotencyStore.Recorded.class);
        assertThat(((IdempotencyStore.Recorded) replay).language()).isEqualTo("es");
    }
}
