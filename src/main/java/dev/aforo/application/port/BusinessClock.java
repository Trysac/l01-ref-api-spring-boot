package dev.aforo.application.port;

import java.time.Instant;

/**
 * Business clock (spec §3.8): fixed by {@code AFORO_CLOCK_FIXED} in test mode, the system clock
 * otherwise. Used for rules, timestamps, token {@code iat}/{@code exp} and their validation.
 */
public interface BusinessClock {

    /** @return the current business instant, truncated to milliseconds */
    Instant now();
}
