package dev.aforo.application.port;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** ES256 access tokens (spec §3.2): issuing and verifying against the business clock. */
public interface AccessTokens {

    /** Lifetime of an access token in seconds. */
    int TTL_SECONDS = 900;

    /**
     * @param userId subject
     * @return a signed compact JWT
     */
    String issue(UUID userId);

    /**
     * @param token compact JWT
     * @return the subject when the token is valid (signature, alg, kid, exp), empty otherwise
     */
    Optional<UUID> verify(String token);

    /** @return the public JWKS document ({@code /.well-known/jwks.json}) */
    Map<String, Object> jwks();
}
