package dev.aforo.application;

import java.util.UUID;

/**
 * The authenticated caller of a use case.
 *
 * @param userId  subject of the access token
 * @param traceId W3C trace id of the request (audit, RN-12)
 */
public record Caller(UUID userId, String traceId) {
}
