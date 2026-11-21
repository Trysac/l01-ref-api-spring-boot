package dev.aforo.application;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-signed iCal feed tokens (RN-13): {@code base64url("cal|<tokenId>|<orgId>").base64url(mac)}.
 * The signature proves the token was issued here; revocation is checked against the stored row.
 */
public final class CalendarTokens {

    private static final String HMAC = "HmacSHA256";
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private final byte[] key;

    /** @param key HMAC key (at least 32 bytes) */
    public CalendarTokens(byte[] key) {
        if (key.length < 32) {
            throw new IllegalArgumentException("calendar key must be at least 32 bytes");
        }
        this.key = key.clone();
    }

    /**
     * @param tokenId token row id
     * @param orgId   organization
     * @return the opaque token
     */
    public String issue(UUID tokenId, UUID orgId) {
        byte[] payload = ("cal|" + tokenId + "|" + orgId).getBytes(StandardCharsets.UTF_8);
        return B64.encodeToString(payload) + "." + B64.encodeToString(sign(payload));
    }

    /**
     * @param token opaque token
     * @param orgId organization of the feed being opened
     * @return the token id when the token is genuine and belongs to the organization
     */
    public Optional<UUID> verify(String token, UUID orgId) {
        if (token == null || token.length() > 512) {
            return Optional.empty();
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot != token.lastIndexOf('.')) {
            return Optional.empty();
        }
        try {
            byte[] payload = Base64.getUrlDecoder().decode(token.substring(0, dot));
            byte[] signature = Base64.getUrlDecoder().decode(token.substring(dot + 1));
            String canonical = B64.encodeToString(payload) + "." + B64.encodeToString(signature);
            if (!canonical.equals(token) || !MessageDigest.isEqual(sign(payload), signature)) {
                return Optional.empty();
            }
            String[] parts = new String(payload, StandardCharsets.UTF_8).split("\\|", -1);
            if (parts.length != 3 || !parts[0].equals("cal") || !parts[2].equals(orgId.toString())) {
                return Optional.empty();
            }
            return Wire.parseUuid(parts[1]);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private byte[] sign(byte[] payload) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(key, HMAC));
            return Arrays.copyOf(mac.doFinal(payload), 24);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
