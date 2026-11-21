package dev.aforo.infrastructure.webhook;

import dev.aforo.application.port.WebhookTargetPolicy;
import dev.aforo.infrastructure.config.AforoRuntime;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * SSRF guard of webhook targets (spec §3.6). In test mode any {@code http}/{@code https} URL is
 * allowed (the conformance receiver listens on loopback). Otherwise the scheme must be
 * {@code https} and every resolved address must be globally routable: loopback, private,
 * link-local, CGNAT (100.64.0.0/10), unique-local, reserved, documentation, benchmarking and
 * multicast ranges are rejected. The check runs at creation and before every attempt, so a DNS
 * change after creation (rebinding) is caught too.
 */
@Component
public class PublicAddressTargetPolicy implements WebhookTargetPolicy {

    private final AforoRuntime runtime;
    private final Resolver resolver;

    /** Name resolution, replaceable in tests. */
    @FunctionalInterface
    interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    /** @param runtime test mode switch */
    @Autowired
    public PublicAddressTargetPolicy(AforoRuntime runtime) {
        this(runtime, InetAddress::getAllByName);
    }

    PublicAddressTargetPolicy(AforoRuntime runtime, Resolver resolver) {
        this.runtime = runtime;
        this.resolver = resolver;
    }

    @Override
    public boolean allowed(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (java.net.URISyntaxException e) {
            return false;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (uri.getHost() == null || uri.getUserInfo() != null) {
            return false;
        }
        if (runtime.testMode()) {
            return scheme.equals("http") || scheme.equals("https");
        }
        if (!scheme.equals("https")) {
            return false;
        }
        try {
            InetAddress[] addresses = resolver.resolve(uri.getHost());
            if (addresses.length == 0) {
                return false;
            }
            for (InetAddress address : addresses) {
                if (!isGlobal(address)) {
                    return false;
                }
            }
            return true;
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /**
     * @param address an address
     * @return true when it is globally routable
     */
    static boolean isGlobal(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int a0 = b[0] & 0xff;
            int a1 = b[1] & 0xff;
            int a2 = b[2] & 0xff;
            return !(a0 == 0 || a0 == 10 || a0 == 127 || a0 >= 224
                    || a0 == 100 && a1 >= 64 && a1 <= 127
                    || a0 == 169 && a1 == 254
                    || a0 == 172 && a1 >= 16 && a1 <= 31
                    || a0 == 192 && a1 == 168
                    || a0 == 192 && a1 == 0 && (a2 == 0 || a2 == 2)
                    || a0 == 192 && a1 == 88 && a2 == 99
                    || a0 == 198 && (a1 == 18 || a1 == 19)
                    || a0 == 198 && a1 == 51 && a2 == 100
                    || a0 == 203 && a1 == 0 && a2 == 113);
        }
        if (address instanceof Inet6Address) {
            int first = b[0] & 0xff;
            if ((first & 0xfe) == 0xfc) {
                return false;
            }
            if (first == 0x20 && (b[1] & 0xff) == 0x01 && (b[2] & 0xff) == 0x0d && (b[3] & 0xff) == 0xb8) {
                return false;
            }
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                mapped &= b[i] == 0;
            }
            if (mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
                try {
                    return isGlobal(InetAddress.getByAddress(new byte[] {b[12], b[13], b[14], b[15]}));
                } catch (UnknownHostException e) {
                    return false;
                }
            }
            return (first & 0xe0) == 0x20;
        }
        return false;
    }
}
