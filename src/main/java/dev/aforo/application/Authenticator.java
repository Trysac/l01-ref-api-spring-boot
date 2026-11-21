package dev.aforo.application;

import dev.aforo.application.port.AccessTokens;
import dev.aforo.application.port.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Resolves a bearer token to an existing user (step 1 of the precedence, spec §3.1). */
@Component
public class Authenticator {

    private final AccessTokens tokens;
    private final UserRepository users;

    Authenticator(AccessTokens tokens, UserRepository users) {
        this.tokens = tokens;
        this.users = users;
    }

    /**
     * @param token compact JWT
     * @return the user id when the token is valid and its subject still exists
     */
    public Optional<UUID> authenticate(String token) {
        return tokens.verify(token).filter(users::existsById);
    }
}
