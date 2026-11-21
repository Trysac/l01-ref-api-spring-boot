package dev.aforo.application.port;

import java.util.Map;

/** Test-mode data operations (spec §3.9), implemented next to the seed loader. */
public interface TestModeOperations {

    /** Restores the seed and clears tokens, idempotency, rate limits, outbox, deliveries and audit. */
    void reset();

    /** @return the {@code Fingerprint} document of the current data set */
    Map<String, Object> fingerprint();

    /** @return the argon2id hash of the seed password, computed once */
    String seedPasswordHash();
}
