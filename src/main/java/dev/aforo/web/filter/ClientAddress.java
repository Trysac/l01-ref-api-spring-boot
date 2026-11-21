package dev.aforo.web.filter;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;

/**
 * Client IP for the per-IP rate limits (spec §3.5): the TCP peer, unless the peer is a trusted
 * proxy; then the right-most {@code X-Forwarded-For} entry that is not itself a trusted proxy.
 */
public final class ClientAddress {

    private ClientAddress() {
    }

    /**
     * @param request        request
     * @param trustedProxies exact IPs of trusted proxies
     * @return the client IP
     */
    public static String of(HttpServletRequest request, Set<String> trustedProxies) {
        return resolve(request.getRemoteAddr(), request.getHeader("X-Forwarded-For"), trustedProxies);
    }

    /**
     * @param peer           TCP peer address
     * @param forwardedFor   X-Forwarded-For header or null
     * @param trustedProxies exact IPs of trusted proxies
     * @return the client IP
     */
    static String resolve(String peer, String forwardedFor, Set<String> trustedProxies) {
        if (forwardedFor == null || !trustedProxies.contains(peer)) {
            return peer;
        }
        String[] hops = forwardedFor.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (!hop.isEmpty() && !trustedProxies.contains(hop)) {
                return hop;
            }
        }
        return peer;
    }
}
