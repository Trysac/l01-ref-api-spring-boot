package dev.aforo.infrastructure.seed;

import dev.aforo.infrastructure.config.AforoRuntime;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Loads the seed at startup: always in test mode (a reset), and on an empty local-lite (H2)
 * database so {@code make run} has data. A PostgreSQL deployment is never seeded implicitly.
 */
@Component
class SeedOnStartup implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SeedOnStartup.class);

    private final AforoRuntime runtime;
    private final JdbcTestModeOperations operations;
    private final DataSource dataSource;

    SeedOnStartup(AforoRuntime runtime, JdbcTestModeOperations operations, DataSource dataSource) {
        this.runtime = runtime;
        this.operations = operations;
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) throws SQLException {
        if (runtime.testMode()) {
            operations.reset();
            LOG.info("Test mode: seed loaded");
        } else if (isH2() && operations.isEmpty()) {
            operations.loadSeed();
            LOG.info("Local-lite: empty H2 database seeded");
        }
    }

    private boolean isH2() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            return connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("h2");
        }
    }
}
