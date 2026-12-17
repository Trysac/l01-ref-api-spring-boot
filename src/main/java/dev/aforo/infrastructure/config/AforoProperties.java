package dev.aforo.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed configuration bound from {@code AFORO_*} environment variables (relaxed binding).
 *
 * @param testMode       {@code AFORO_TEST_MODE}: {@code true} or {@code 1} enables test mode (spec §3.9)
 * @param clockFixed     {@code AFORO_CLOCK_FIXED}: RFC 3339 instant, honoured only in test mode (spec §3.8)
 * @param trustedProxies {@code AFORO_TRUSTED_PROXIES}: comma-separated exact IPs allowed to set
 *                       {@code X-Forwarded-For} (spec §3.5)
 * @param secretKey      {@code AFORO_SECRET_KEY}: base64 key (32+ bytes) for cursors and secrets at
 *                       rest; random per process when empty
 * @param testBindAny    {@code AFORO_TEST_BIND_ANY}: {@code true} lets test mode listen on every
 *                       interface (containers only: the port must be published on loopback)
 */
@ConfigurationProperties(prefix = "aforo")
public record AforoProperties(String testMode, String clockFixed, String trustedProxies, String secretKey,
                              String testBindAny) {

    /** @return true when {@code AFORO_TEST_MODE} is {@code true} or {@code 1} */
    public boolean testModeEnabled() {
        return "true".equalsIgnoreCase(testMode) || "1".equals(testMode);
    }

    /** @return true when {@code AFORO_TEST_BIND_ANY} is {@code true} or {@code 1} */
    public boolean testBindAnyEnabled() {
        return "true".equalsIgnoreCase(testBindAny) || "1".equals(testBindAny);
    }
}
