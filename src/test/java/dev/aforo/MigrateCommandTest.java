package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code migrate} must not report success when there is nothing that outlives the process: with an
 * in-memory H2 database (the default URL) the migrations are lost on exit. Runs the real command in
 * its own JVM because a successful run exits the process.
 */
class MigrateCommandTest {

    @TempDir
    Path dir;

    private record Run(int exitCode, String output) {
    }

    private Run migrate(String... extra) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), AforoApplication.class.getName(), "migrate"));
        command.addAll(List.of(extra));
        File log = dir.resolve("migrate.log").toFile();
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log);
        builder.environment().keySet().removeIf(name -> name.startsWith("SPRING_") || name.startsWith("AFORO_"));
        Process process = builder.start();
        try {
            assertThat(process.waitFor(120, TimeUnit.SECONDS)).as("migrate ended").isTrue();
        } finally {
            process.destroyForcibly();
        }
        return new Run(process.exitValue(), Files.readString(log.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void refusesTheDefaultInMemoryDatabase() throws Exception {
        Run run = migrate();
        assertThat(run.exitCode()).as(run.output()).isEqualTo(1);
        assertThat(run.output()).contains("migrate needs a persistent database", "SPRING_DATASOURCE_URL");
    }

    @Test
    void refusesAnExplicitInMemoryDatabaseForFlyway() throws Exception {
        Run run = migrate("--spring.datasource.url=jdbc:h2:file:" + dir.resolve("app"),
                "--spring.flyway.url=jdbc:h2:mem:flyway-only", "--spring.flyway.user=sa");
        assertThat(run.exitCode()).as(run.output()).isEqualTo(1);
        assertThat(run.output()).contains("migrate needs a persistent database");
    }

    @Test
    void migratesADatabaseThatOutlivesTheProcess() throws Exception {
        Run run = migrate("--spring.datasource.url=jdbc:h2:file:" + dir.resolve("db")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
                "--aforo.secret-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        assertThat(run.exitCode()).as(run.output()).isZero();
        assertThat(dir.resolve("db.mv.db")).exists();
    }
}
