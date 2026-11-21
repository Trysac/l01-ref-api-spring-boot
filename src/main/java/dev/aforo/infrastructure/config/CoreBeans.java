package dev.aforo.infrastructure.config;

import dev.aforo.application.CalendarTokens;
import dev.aforo.application.Cursors;
import dev.aforo.application.port.BusinessClock;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Clock, keys and cursor codec. */
@Configuration
@EnableScheduling
public class CoreBeans {

    private static final Logger LOG = LoggerFactory.getLogger(CoreBeans.class);

    /**
     * Process key material: derived from {@code AFORO_SECRET_KEY} when set, random otherwise.
     *
     * @param secretKey 32 bytes
     */
    public record KeyMaterial(byte[] secretKey) {

        /**
         * @param purpose label of the derived key
         * @return a 32-byte key for that purpose
         */
        public byte[] derive(String purpose) {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                digest.update(secretKey);
                digest.update(purpose.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return digest.digest();
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof KeyMaterial k && Arrays.equals(secretKey, k.secretKey);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(secretKey);
        }

        @Override
        public String toString() {
            return "KeyMaterial[redacted]";
        }
    }

    @Bean
    KeyMaterial keyMaterial(AforoProperties properties, AforoRuntime runtime,
                            @Value("${spring.datasource.url:}") String datasourceUrl) {
        return keyMaterial(properties.secretKey(), runtime.testMode(), datasourceUrl);
    }

    /**
     * Security review F-02: outside test mode a persistent database needs a stable key, or after
     * a restart webhook secrets cannot be decrypted and cursors and calendar tokens stop working.
     * A random per-process key is allowed only in test mode or on an in-memory H2 database.
     *
     * @param secretKey     {@code AFORO_SECRET_KEY} (base64) or empty
     * @param testMode      test mode switch
     * @param datasourceUrl JDBC URL
     * @return the key material
     */
    static KeyMaterial keyMaterial(String secretKey, boolean testMode, String datasourceUrl) {
        if (secretKey != null && !secretKey.isBlank()) {
            byte[] key = Base64.getDecoder().decode(secretKey.trim());
            if (key.length < 32) {
                throw new IllegalStateException("AFORO_SECRET_KEY must decode to at least 32 bytes");
            }
            return new KeyMaterial(key);
        }
        boolean inMemory = datasourceUrl != null && datasourceUrl.startsWith("jdbc:h2:mem:");
        if (!testMode && !inMemory) {
            throw new IllegalStateException("AFORO_SECRET_KEY is required outside test mode with a persistent "
                    + "database: set it to a base64 value of at least 32 random bytes (e.g. `openssl rand -base64 32`)");
        }
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return new KeyMaterial(key);
    }

    @Bean
    Cursors cursors(KeyMaterial keys) {
        return new Cursors(keys.derive("cursor"));
    }

    @Bean
    CalendarTokens calendarTokens(KeyMaterial keys) {
        return new CalendarTokens(keys.derive("calendar"));
    }

    /**
     * Business clock (spec §3.8): {@code AFORO_CLOCK_FIXED} only together with test mode.
     *
     * @param properties typed properties
     * @param runtime    runtime switches
     * @return the clock
     */
    @Bean
    BusinessClock businessClock(AforoProperties properties, AforoRuntime runtime) {
        String fixed = properties.clockFixed();
        if (fixed != null && !fixed.isBlank()) {
            if (!runtime.testMode()) {
                LOG.warn("AFORO_CLOCK_FIXED is ignored without AFORO_TEST_MODE=true");
            } else {
                Instant instant;
                try {
                    instant = OffsetDateTime.parse(fixed.trim()).toInstant().truncatedTo(ChronoUnit.MILLIS);
                } catch (DateTimeParseException e) {
                    throw new IllegalStateException("AFORO_CLOCK_FIXED is not an RFC 3339 instant: " + fixed, e);
                }
                LOG.info("Business clock fixed at {}", instant);
                return () -> instant;
            }
        }
        return () -> Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
