package dev.aforo.application;

import java.sql.SQLException;
import java.util.Locale;

/**
 * Recognizes the unique-constraint violation behind a persistence failure, so only the right
 * one becomes {@code slug-taken}, {@code email-taken} or {@code member-exists}; foreign-key or
 * not-null violations stay errors. Works on PostgreSQL and H2 (SQLState 23505, the constraint or
 * column name in the message).
 */
public final class UniqueViolations {

    /** SQLState of a unique violation (both PostgreSQL and H2). */
    static final String UNIQUE_VIOLATION = "23505";

    private UniqueViolations() {
    }

    /**
     * @param failure the persistence failure
     * @param marker  constraint or column name that identifies the violated key
     * @return true when the failure is a unique violation of that key
     */
    public static boolean of(Throwable failure, String marker) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && UNIQUE_VIOLATION.equals(sql.getSQLState())
                    && sql.getMessage() != null && sql.getMessage().toLowerCase(Locale.ROOT).contains(marker)) {
                return true;
            }
            if (cause.getCause() == cause) {
                return false;
            }
        }
        return false;
    }
}
