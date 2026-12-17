package dev.aforo.infrastructure.config;

import dev.aforo.application.port.RuntimeSettings;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Runtime switches derived from {@link AforoProperties}. Refuses to start in test mode unless
 * the server listens on a loopback address: test mode hands out owner tokens without a password
 * (spec §3.9).
 */
@Component
public class AforoRuntime implements RuntimeSettings {

    private static final Logger LOG = LoggerFactory.getLogger(AforoRuntime.class);

    private final boolean testMode;
    private final Set<String> trustedProxies;

    /**
     * @param properties    typed properties
     * @param serverAddress {@code server.address}
     */
    public AforoRuntime(AforoProperties properties, @Value("${server.address:}") String serverAddress) {
        this.testMode = properties.testModeEnabled();
        if (testMode && !isLoopback(serverAddress)
                && !(properties.testBindAnyEnabled() && isWildcard(serverAddress))) {
            throw new IllegalStateException("AFORO_TEST_MODE requires server.address to be a loopback address, got '"
                    + serverAddress + "'");
        }
        if (testMode && !isLoopback(serverAddress)) {
            LOG.warn("Test mode listens on {} (AFORO_TEST_BIND_ANY): publish the port on loopback only",
                    serverAddress);
        }
        if (testMode) {
            LOG.warn("Test mode is ON: /__test__ endpoints are enabled; never use it in a deployment");
        }
        String proxies = properties.trustedProxies() == null ? "" : properties.trustedProxies();
        this.trustedProxies = Arrays.stream(proxies.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean testMode() {
        return testMode;
    }

    @Override
    public Set<String> trustedProxies() {
        return trustedProxies;
    }

    /**
     * @param address configured bind address
     * @return true for the literal wildcard addresses {@code 0.0.0.0}, {@code ::} and {@code [::]}
     */
    static boolean isWildcard(String address) {
        if (address == null) {
            return false;
        }
        String trimmed = address.trim();
        return trimmed.equals("0.0.0.0") || trimmed.equals("::") || trimmed.equals("[::]");
    }

    /**
     * @param address configured bind address (empty means every interface)
     * @return true for a literal or resolved loopback address
     */
    static boolean isLoopback(String address) {
        if (address == null || address.isBlank()) {
            return false;
        }
        try {
            return InetAddress.getByName(address.trim()).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
