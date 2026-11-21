package dev.aforo.infrastructure.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import dev.aforo.application.Wire;
import dev.aforo.application.port.AccessTokens;
import dev.aforo.application.port.BusinessClock;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * ES256 access tokens signed with an ephemeral P-256 key generated at startup (spec §3.2).
 * Verification accepts exactly ES256 with our {@code kid}, rejects embedded or remote keys
 * ({@code jwk}, {@code jku}, {@code x5u}, {@code x5c}) and checks {@code exp}/{@code iat}
 * against the business clock.
 */
@Component
public class JwtAccessTokens implements AccessTokens {

    private static final long CLOCK_SKEW_SECONDS = 60;

    private final BusinessClock clock;
    private final ECKey key;
    private final ECDSASigner signer;
    private final ECDSAVerifier verifier;

    /** @param clock business clock */
    public JwtAccessTokens(BusinessClock clock) {
        this.clock = clock;
        try {
            this.key = new ECKeyGenerator(Curve.P_256)
                    .keyID("aforo-" + UUID.randomUUID().toString().substring(0, 8))
                    .algorithm(JWSAlgorithm.ES256)
                    .keyUse(KeyUse.SIGNATURE)
                    .generate();
            this.signer = new ECDSASigner(key);
            this.verifier = new ECDSAVerifier(key.toPublicJWK());
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot create the signing key", e);
        }
    }

    @Override
    public String issue(UUID userId) {
        Instant now = clock.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(TTL_SECONDS)))
                .jwtID(UUID.randomUUID().toString())
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(JOSEObjectType.JWT).keyID(key.getKeyID()).build(), claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return jwt.serialize();
    }

    @Override
    public Optional<UUID> verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            JWSHeader header = jwt.getHeader();
            if (!JWSAlgorithm.ES256.equals(header.getAlgorithm()) || !key.getKeyID().equals(header.getKeyID())
                    || header.getJWK() != null || header.getJWKURL() != null || header.getX509CertURL() != null
                    || header.getX509CertChain() != null || header.getCriticalParams() != null) {
                return Optional.empty();
            }
            if (!jwt.verify(verifier)) {
                return Optional.empty();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date exp = claims.getExpirationTime();
            Date iat = claims.getIssueTime();
            if (exp == null || iat == null || claims.getJWTID() == null || claims.getSubject() == null) {
                return Optional.empty();
            }
            Instant now = clock.now();
            if (!exp.toInstant().isAfter(now) || iat.toInstant().isAfter(now.plusSeconds(CLOCK_SKEW_SECONDS))) {
                return Optional.empty();
            }
            return Wire.parseUuid(claims.getSubject());
        } catch (ParseException | JOSEException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** @return the public JWKS document */
    public Map<String, Object> jwks() {
        return new JWKSet(key.toPublicJWK()).toJSONObject(true);
    }
}
