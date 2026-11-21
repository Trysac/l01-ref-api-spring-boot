package dev.aforo.infrastructure.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * Bounds row-lock waits on PostgreSQL (code review m5): every pooled connection runs
 * {@code SET lock_timeout = '5s'}, so a request waiting on a hot event row fails after 5 s
 * instead of waiting until the pool times out. The failure is answered as
 * {@code 500 internal-error} with {@code Retry-After} (the contract has no 503). H2 uses its
 * own {@code LOCK_TIMEOUT} URL setting. An explicit {@code connection-init-sql} is kept.
 */
@Component
public class PostgresLockTimeout implements BeanPostProcessor {

    /** Statement run on every new PostgreSQL connection. */
    public static final String INIT_SQL = "SET lock_timeout = '5s'";

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof HikariDataSource hikari) {
            apply(hikari);
        }
        return bean;
    }

    /**
     * @param hikari the pool (not started yet)
     */
    static void apply(HikariDataSource hikari) {
        String url = hikari.getJdbcUrl();
        if (url != null && url.startsWith("jdbc:postgresql:") && hikari.getConnectionInitSql() == null) {
            hikari.setConnectionInitSql(INIT_SQL);
        }
    }
}
