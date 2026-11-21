package dev.aforo.infrastructure.seed;

import dev.aforo.infrastructure.config.AforoRuntime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Loads the seed at startup in test mode only (a reset). Outside test mode nothing is seeded,
 * not even an empty local-lite database: the demo accounts share a published password
 * (security review F-04).
 */
@Component
class SeedOnStartup implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SeedOnStartup.class);

    private final AforoRuntime runtime;
    private final JdbcTestModeOperations operations;

    SeedOnStartup(AforoRuntime runtime, JdbcTestModeOperations operations) {
        this.runtime = runtime;
        this.operations = operations;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (runtime.testMode()) {
            operations.reset();
            LOG.info("Test mode: seed loaded");
        }
    }
}
