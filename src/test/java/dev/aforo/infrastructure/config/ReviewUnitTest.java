package dev.aforo.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import dev.aforo.application.UniqueViolations;
import dev.aforo.application.model.WebhookDeliveryEntity;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** Unit-level review fixes: F-02, m5, m6, M2. */
class ReviewUnitTest {

    @Test
    void aSecretKeyIsRequiredOutsideTestModeOnAPersistentDatabase() {
        assertThatThrownBy(() -> CoreBeans.keyMaterial("", false, "jdbc:postgresql://db/aforo"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("AFORO_SECRET_KEY");
        assertThatThrownBy(() -> CoreBeans.keyMaterial(null, false, "jdbc:h2:file:./data/aforo"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(CoreBeans.keyMaterial("", false, "jdbc:h2:mem:aforo")).isNotNull();
        assertThat(CoreBeans.keyMaterial("", true, "jdbc:postgresql://db/aforo")).isNotNull();
        assertThat(CoreBeans.keyMaterial("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", false, "jdbc:postgresql://db/a"))
                .isNotNull();
        assertThatThrownBy(() -> CoreBeans.keyMaterial("AAAA", false, "jdbc:postgresql://db/a"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void postgresConnectionsGetALockTimeout() {
        try (HikariDataSource pg = new HikariDataSource(); HikariDataSource h2 = new HikariDataSource()) {
            pg.setJdbcUrl("jdbc:postgresql://localhost/aforo");
            h2.setJdbcUrl("jdbc:h2:mem:x");
            PostgresLockTimeout.apply(pg);
            PostgresLockTimeout.apply(h2);
            assertThat(pg.getConnectionInitSql()).isEqualTo("SET lock_timeout = '5s'");
            assertThat(h2.getConnectionInitSql()).isNull();
        }
    }

    @Test
    void onlyTheNamedUniqueViolationIsRecognized() {
        DataIntegrityViolationException unique = new DataIntegrityViolationException("x", new SQLException(
                "duplicate key value violates unique constraint \"organizations_slug_key\"", "23505"));
        DataIntegrityViolationException foreignKey = new DataIntegrityViolationException("x", new SQLException(
                "insert violates foreign key constraint \"memberships_user_id_fkey\" (slug)", "23503"));
        assertThat(UniqueViolations.of(unique, "slug")).isTrue();
        assertThat(UniqueViolations.of(unique, "email_normalized")).isFalse();
        assertThat(UniqueViolations.of(foreignKey, "slug")).isFalse();
        assertThat(UniqueViolations.of(new RuntimeException(), "slug")).isFalse();
    }

    @Test
    void aResultWithALostLeaseIsDropped() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        WebhookDeliveryEntity d = new WebhookDeliveryEntity(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                null, "booking.confirmed", UUID.randomUUID(), UUID.randomUUID(), "{}", now, now, null);
        Instant first = now.plusSeconds(60);
        d.claim(now, first);
        Instant second = now.plusSeconds(120);
        d.claim(now.plusSeconds(61), second);
        assertThat(d.complete(first, false, true, 204, now, now)).isFalse();
        assertThat(d.getAttempts()).isZero();
        assertThat(d.complete(second, false, true, 204, now, now)).isTrue();
        assertThat(d.getAttempts()).isEqualTo(1);
        assertThat(d.complete(second, false, true, 204, now, now)).isFalse();
    }
}
