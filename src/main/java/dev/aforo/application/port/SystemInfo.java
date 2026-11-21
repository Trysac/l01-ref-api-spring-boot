package dev.aforo.application.port;

/** Readiness facts (sheet §3, u605): build version, database and schema migrations. */
public interface SystemInfo {

    /** @return the application version */
    String version();

    /** @return true when the database answers */
    boolean databaseUp();

    /**
     * @return the applied Flyway schema version, e.g. {@code 3}, or {@code pending} when
     *         migrations are pending or failed
     */
    String schemaVersion();

    /** @return true when no migration is pending or failed */
    boolean migrationsApplied();
}
