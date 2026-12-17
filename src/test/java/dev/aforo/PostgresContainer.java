package dev.aforo;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One PostgreSQL 18 container (Testcontainers) per test JVM, for the Docker phase
 * (odd/tasks/docker-phase.md D1). The image is pinned by tag and digest (docs/docker-phase.md);
 * Ryuk is not used (official images only), so a shutdown hook stops the container.
 */
public final class PostgresContainer {

    /** Official image, pinned by tag and digest. */
    public static final String IMAGE = "postgres:18.7-trixie@sha256:"
            + "768da55bc59463b98ff61568830df30af8bd092a37cd58b96de65ce3ceb8b2a1";

    private static PostgreSQLContainer container;

    private PostgresContainer() {
    }

    /** @return the running container, started on first use */
    public static synchronized PostgreSQLContainer get() {
        if (container == null) {
            PostgreSQLContainer started = new PostgreSQLContainer(DockerImageName.parse(IMAGE)
                    .asCompatibleSubstituteFor("postgres"))
                    .withDatabaseName("aforo")
                    .withLabel("dev.aforo.project", "aforo-l01")
                    .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(512L * 1024 * 1024));
            started.start();
            Runtime.getRuntime().addShutdownHook(new Thread(started::stop, "postgres-container-stop"));
            container = started;
        }
        return container;
    }

    private static void apply(ConfigurableApplicationContext context) {
        PostgreSQLContainer pg = get();
        TestPropertyValues.of(
                "spring.datasource.url=" + pg.getJdbcUrl(),
                "spring.datasource.username=" + pg.getUsername(),
                "spring.datasource.password=" + pg.getPassword()).applyTo(context.getEnvironment());
    }

    /** Points the context at PostgreSQL only when {@code AFORO_TEST_DB=postgres} (the whole suite). */
    public static class OptIn implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            if ("postgres".equals(System.getenv("AFORO_TEST_DB"))) {
                apply(context);
            }
        }
    }

    /** Always points the context at PostgreSQL (tests tagged {@code docker}). */
    public static class Always implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            apply(context);
        }
    }
}
