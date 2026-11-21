package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.model.RefreshTokenEntity;
import dev.aforo.application.model.UserEntity;
import dev.aforo.application.port.AccessTokens;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.MembershipRepository;
import dev.aforo.application.port.PasswordHasher;
import dev.aforo.application.port.RefreshTokenRepository;
import dev.aforo.application.port.UserRepository;
import dev.aforo.application.view.Views;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registration, login, refresh rotation with family revocation, logout and {@code /me} (spec §3.2). */
@Service
public class AuthService {

    /** Refresh token lifetime. */
    public static final Duration REFRESH_TTL = Duration.ofDays(14);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final MembershipRepository memberships;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordHasher hasher;
    private final AccessTokens accessTokens;
    private final BusinessClock clock;
    private volatile String dummyHash;

    AuthService(UserRepository users, MembershipRepository memberships, RefreshTokenRepository refreshTokens,
                PasswordHasher hasher, AccessTokens accessTokens, BusinessClock clock) {
        this.users = users;
        this.memberships = memberships;
        this.refreshTokens = refreshTokens;
        this.hasher = hasher;
        this.accessTokens = accessTokens;
        this.clock = clock;
    }

    /**
     * {@code POST /auth/register}: 400, 422, then {@code 409 email-taken} (case-insensitive).
     *
     * @param body request body
     * @return a token pair of the new user
     */
    @Transactional
    public Views.TokenPair register(Payload body) {
        JsonNode json = body.read("RegisterRequest");
        String email = json.get("email").asText();
        if (users.existsByEmailNormalized(UserEntity.normalize(email))) {
            throw ApiException.of(ProblemCode.EMAIL_TAKEN);
        }
        String locale = json.hasNonNull("locale") ? json.get("locale").asText() : "en";
        UserEntity user = new UserEntity(UUID.randomUUID(), email.trim(), json.get("displayName").asText(), locale,
                hasher.hash(json.get("password").asText()), clock.now());
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (UniqueViolations.of(e, "email_normalized")) {
                throw ApiException.of(ProblemCode.EMAIL_TAKEN);
            }
            throw e;
        }
        return issue(user, UUID.randomUUID(), null);
    }

    /**
     * {@code POST /auth/login}: the same {@code 401 invalid-credentials} for a wrong email or password.
     *
     * @param body request body
     * @return a token pair (a new refresh token family)
     */
    @Transactional
    public Views.TokenPair login(Payload body) {
        JsonNode json = body.read("LoginRequest");
        String password = json.get("password").asText();
        UserEntity user = users.findByEmailNormalized(UserEntity.normalize(json.get("email").asText())).orElse(null);
        if (user == null) {
            hasher.matches(password, dummyHash());
            throw ApiException.of(ProblemCode.INVALID_CREDENTIALS);
        }
        if (!hasher.matches(password, user.getPasswordHash())) {
            throw ApiException.of(ProblemCode.INVALID_CREDENTIALS);
        }
        return issue(user, UUID.randomUUID(), null);
    }

    /**
     * {@code POST /auth/refresh}: rotates the token. Presenting a rotated token revokes the whole
     * family and answers {@code refresh-reused}; any other unusable token is {@code unauthorized}.
     *
     * @param body request body
     * @return the new token pair
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Views.TokenPair refresh(Payload body) {
        JsonNode json = body.read("RefreshRequest");
        Instant now = clock.now();
        RefreshTokenEntity token = refreshTokens.lockByHash(Wire.sha256Hex(json.get("refreshToken").asText()))
                .orElseThrow(() -> ApiException.of(ProblemCode.UNAUTHORIZED));
        if (token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw ApiException.of(ProblemCode.UNAUTHORIZED);
        }
        if (token.getUsedAt() != null) {
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            throw ApiException.of(ProblemCode.REFRESH_REUSED);
        }
        UserEntity user = users.findById(token.getUserId())
                .orElseThrow(() -> ApiException.of(ProblemCode.UNAUTHORIZED));
        token.markUsed(now);
        return issue(user, token.getFamilyId(), token.getId());
    }

    /**
     * {@code POST /auth/logout}: revokes the family of the presented token; idempotent.
     *
     * @param caller authenticated caller
     * @param body   request body
     */
    @Transactional
    public void logout(Caller caller, Payload body) {
        JsonNode json = body.read("RefreshRequest");
        refreshTokens.lockByHash(Wire.sha256Hex(json.get("refreshToken").asText()))
                .filter(t -> t.getUserId().equals(caller.userId()))
                .ifPresent(t -> refreshTokens.revokeFamily(t.getFamilyId(), clock.now()));
    }

    /**
     * {@code GET /me}.
     *
     * @param caller authenticated caller
     * @return the user with its memberships by creation order
     */
    @Transactional(readOnly = true)
    public Views.Me me(Caller caller) {
        UserEntity user = users.findById(caller.userId()).orElseThrow(() -> ApiException.of(ProblemCode.UNAUTHORIZED));
        return new Views.Me(user.getId(), user.getEmail(), user.getDisplayName(), user.getLocale(),
                memberships.findByUserIdOrderBySeqAsc(user.getId()).stream()
                        .map(m -> new Views.MeMembership(m.getOrgId(), m.getRole().wire()))
                        .toList());
    }

    private Views.TokenPair issue(UserEntity user, UUID familyId, UUID parentId) {
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        Instant now = clock.now();
        refreshTokens.save(new RefreshTokenEntity(UUID.randomUUID(), Wire.sha256Hex(refresh), user.getId(), familyId,
                parentId, now, now.plus(REFRESH_TTL)));
        return new Views.TokenPair(accessTokens.issue(user.getId()), refresh, "Bearer", AccessTokens.TTL_SECONDS,
                Views.User.of(user));
    }

    private String dummyHash() {
        String hash = dummyHash;
        if (hash == null) {
            byte[] random = new byte[16];
            RANDOM.nextBytes(random);
            hash = hasher.hash(Base64.getEncoder().encodeToString(random));
            dummyHash = hash;
        }
        return hash;
    }
}
