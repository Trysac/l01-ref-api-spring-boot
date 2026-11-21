package dev.aforo.application.port;

/** Fixed-window rate limits measured on the real clock (spec §3.5). */
public interface RateLimiter {

    /**
     * Outcome of one counted request.
     *
     * @param policy           policy name
     * @param quota            requests allowed per window
     * @param windowSeconds    window length
     * @param remaining        requests left in the window after this one
     * @param resetSeconds     seconds until the window resets
     * @param allowed          false when the quota was exceeded
     */
    record Decision(String policy, int quota, int windowSeconds, int remaining, int resetSeconds, boolean allowed) {
    }

    /**
     * Counts one request.
     *
     * @param policy policy name ({@code user}, {@code login}, {@code register}, {@code refresh},
     *               {@code invite})
     * @param key    user id or client IP
     * @return the decision
     */
    Decision hit(String policy, String key);

    /** Clears every counter ({@code POST /__test__/reset}). */
    void clear();
}
