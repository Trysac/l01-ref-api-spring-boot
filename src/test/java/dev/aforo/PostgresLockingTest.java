package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;

/**
 * Docker phase D1/D2: the PostgreSQL-only parts of the concurrency strategy on a real
 * PostgreSQL 18 (Testcontainers): the Flyway schema V1-V5, {@code lock_timeout} on every pooled
 * connection (PostgresLockTimeout), {@code SELECT ... FOR UPDATE} blocking a second writer on the
 * event row, and {@code FOR UPDATE SKIP LOCKED} giving two dispatchers disjoint rows.
 */
@Tag("docker")
@ContextConfiguration(initializers = PostgresContainer.Always.class)
class PostgresLockingTest extends ApiTestSupport {

    private static final String DUE_EVENTS = "select id from aforo.events order by id fetch first 3 rows only";

    @Autowired
    private DataSource dataSource;

    @Test
    void runsOnPostgres18WithTheFullSchemaAndALockTimeout() throws SQLException {
        try (Connection c = dataSource.getConnection()) {
            assertThat(c.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
            assertThat(c.getMetaData().getDatabaseMajorVersion()).isEqualTo(18);
            assertThat(single(c, "show lock_timeout")).isEqualTo("5s");
            assertThat(single(c, "select max(version) from aforo.flyway_schema_history where success"))
                    .isEqualTo("5");
        }
    }

    @Test
    void forUpdateBlocksAndSkipLockedSkips() throws SQLException {
        try (Connection first = dataSource.getConnection(); Connection second = dataSource.getConnection()) {
            first.setAutoCommit(false);
            second.setAutoCommit(false);
            List<String> held = ids(first, DUE_EVENTS + " for update skip locked");
            assertThat(held).hasSize(3);
            List<String> other = ids(second, DUE_EVENTS + " for update skip locked");
            Set<String> overlap = new HashSet<>(held);
            overlap.retainAll(other);
            assertThat(overlap).isEmpty();
            try (PreparedStatement nowait = second.prepareStatement(
                    "select id from aforo.events where id = ?::uuid for update nowait")) {
                nowait.setString(1, held.get(0));
                SQLException blocked = null;
                try {
                    nowait.executeQuery().close();
                } catch (SQLException e) {
                    blocked = e;
                }
                assertThat(blocked == null ? null : blocked.getSQLState()).isEqualTo("55P03");
            }
            second.rollback();
            first.rollback();
        }
    }

    private static List<String> ids(Connection c, String sql) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ids.add(rs.getString(1));
            }
        }
        return ids;
    }

    private static String single(Connection c, String sql) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getString(1);
        }
    }
}
