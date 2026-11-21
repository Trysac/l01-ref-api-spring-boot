package dev.aforo.infrastructure.config;

import dev.aforo.application.port.SystemInfo;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;

/** Readiness facts from the build info, the datasource and Flyway. */
@Component
public class FlywaySystemInfo implements SystemInfo {

    private final ObjectProvider<BuildProperties> build;
    private final ObjectProvider<Flyway> flyway;
    private final DataSource dataSource;

    FlywaySystemInfo(ObjectProvider<BuildProperties> build, ObjectProvider<Flyway> flyway, DataSource dataSource) {
        this.build = build;
        this.flyway = flyway;
        this.dataSource = dataSource;
    }

    @Override
    public String version() {
        BuildProperties properties = build.getIfAvailable();
        return properties == null || properties.getVersion() == null ? "unknown" : properties.getVersion();
    }

    @Override
    public boolean databaseUp() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(2);
        } catch (SQLException e) {
            return false;
        }
    }

    @Override
    public String schemaVersion() {
        MigrationInfoService info = info();
        MigrationInfo current = info == null ? null : info.current();
        return current == null || current.getVersion() == null ? "none" : current.getVersion().getVersion();
    }

    @Override
    public boolean migrationsApplied() {
        MigrationInfoService info = info();
        return info != null && info.pending().length == 0 && info.current() != null
                && !info.current().getState().isFailed();
    }

    private MigrationInfoService info() {
        Flyway bean = flyway.getIfAvailable();
        try {
            return bean == null ? null : bean.info();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
