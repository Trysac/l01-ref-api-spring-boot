package dev.aforo.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jwt.SignedJWT;
import dev.aforo.infrastructure.config.CoreBeans;
import dev.aforo.infrastructure.security.AesGcmSecretCipher;
import dev.aforo.infrastructure.security.Argon2PasswordHasher;
import dev.aforo.infrastructure.security.JwtAccessTokens;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** argon2id, JWT and secret cipher adapters. */
class InfrastructureTest {

    @Test
    void argon2idUsesTheFamilyParametersAndVerifies() {
        Argon2PasswordHasher hasher = new Argon2PasswordHasher();
        String hash = hasher.hash("Correct-Horse-12");
        assertThat(hash).startsWith("$argon2id$v=19$m=19456,t=2,p=1$");
        assertThat(hasher.matches("Correct-Horse-12", hash)).isTrue();
        assertThat(hasher.matches("Wrong-Horse-12", hash)).isFalse();
        assertThat(hasher.matches("x", "not-a-hash")).isFalse();
        assertThat(hasher.hash("Correct-Horse-12")).isNotEqualTo(hash);
    }

    @Test
    void accessTokensFollowTheBusinessClock() throws Exception {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2027-03-01T12:00:00Z"));
        JwtAccessTokens tokens = new JwtAccessTokens(now::get);
        UUID user = UUID.randomUUID();
        String token = tokens.issue(user);
        SignedJWT jwt = SignedJWT.parse(token);
        assertThat(jwt.getHeader().getAlgorithm().getName()).isEqualTo("ES256");
        assertThat(jwt.getHeader().getKeyID()).isNotBlank();
        assertThat(jwt.getJWTClaimsSet().getExpirationTime().toInstant()).isEqualTo(now.get().plusSeconds(900));
        assertThat(tokens.verify(token)).contains(user);
        now.set(now.get().plusSeconds(900));
        assertThat(tokens.verify(token)).isEmpty();
        assertThat(new JwtAccessTokens(now::get).verify(tokens.issue(user))).isEmpty();
        assertThat(tokens.jwks().toString()).doesNotContain("\"d\"");
    }

    @Test
    void secretsAreEncryptedAndRecoverable() {
        AesGcmSecretCipher cipher = new AesGcmSecretCipher(new CoreBeans.KeyMaterial(new byte[32]));
        String encrypted = cipher.encrypt("whsec_abc");
        assertThat(encrypted).doesNotContain("whsec");
        assertThat(cipher.encrypt("whsec_abc")).isNotEqualTo(encrypted);
        assertThat(cipher.decrypt(encrypted)).isEqualTo("whsec_abc");
    }

    @Test
    void keyMaterialDerivesDistinctKeys() {
        CoreBeans.KeyMaterial keys = new CoreBeans.KeyMaterial(new byte[32]);
        assertThat(keys.derive("a")).hasSize(32).isNotEqualTo(keys.derive("b"));
        assertThat(keys.toString()).isEqualTo("KeyMaterial[redacted]");
    }
}
