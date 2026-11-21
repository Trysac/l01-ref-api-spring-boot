package dev.aforo.application.port;

import java.time.Instant;
import java.util.UUID;

/**
 * Idempotency records (RN-05), keyed by (user, key). A key is first claimed in its own committed
 * transaction (so concurrent duplicates see it), then completed in the transaction of the
 * booking (201) or right after the rejection (409); other outcomes release it.
 */
public interface IdempotencyStore {

    /** Outcome of a claim. */
    sealed interface Claim {
    }

    /** The key is now held by this request. */
    record Claimed() implements Claim {
    }

    /** Another request holds the key and has not finished. @param sameBody whether the hash matches */
    record InProgress(boolean sameBody) implements Claim {
    }

    /**
     * A recorded outcome.
     *
     * @param sameBody whether the hash matches
     * @param status   recorded HTTP status
     * @param body     recorded body
     * @param language recorded {@code Content-Language} of a problem, or null
     */
    record Recorded(boolean sameBody, int status, byte[] body, String language) implements Claim {
    }

    /**
     * @param userId      user
     * @param key         Idempotency-Key
     * @param requestHash SHA-256 of the canonical body
     * @param now         business clock
     * @param expiresAt   expiry (24 h)
     * @return the claim
     */
    Claim claim(UUID userId, UUID key, String requestHash, Instant now, Instant expiresAt);

    /**
     * Records the response; participates in the caller's transaction when there is one.
     *
     * @param userId user
     * @param key    key
     * @param status HTTP status
     * @param body     response body
     * @param language {@code Content-Language} of a problem body (replayed with it, RN-14), or null
     */
    void complete(UUID userId, UUID key, int status, byte[] body, String language);

    /**
     * Frees a key whose outcome is not recorded.
     *
     * @param userId user
     * @param key    key
     */
    void release(UUID userId, UUID key);
}
