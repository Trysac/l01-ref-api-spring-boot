package dev.aforo.application;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Opaque, HMAC-signed pagination cursors (spec §3.3). A cursor carries the keyset position of
 * the last row of a page and is bound to the listing it came from (its scope), so a modified,
 * truncated or foreign cursor is {@code 400 invalid-cursor}.
 */
public final class Cursors {

    private static final String HMAC = "HmacSHA256";
    private static final int MAX_LENGTH = 512;
    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final byte[] key;

    /** @param key HMAC key (at least 32 bytes) */
    public Cursors(byte[] key) {
        if (key.length < 32) {
            throw new IllegalArgumentException("cursor key must be at least 32 bytes");
        }
        this.key = key.clone();
    }

    /**
     * A parsed {@code limit} and {@code cursor} pair.
     *
     * @param limit page size 1..100
     * @param after keyset values of the previous page's last row; empty for the first page
     */
    public record PageRequest(int limit, List<String> after) {

        /** @return true for the first page */
        public boolean first() {
            return after.isEmpty();
        }

        /**
         * @param index position in the keyset
         * @return the value as a long
         */
        public long afterLong(int index) {
            return first() ? 0L : Long.parseLong(after.get(index));
        }
    }

    /**
     * A page of results.
     *
     * @param data       rows
     * @param nextCursor cursor of the next page, null on the last one
     * @param <T>        row type
     */
    public record Page<T>(List<T> data, String nextCursor) {
    }

    /**
     * 400 phase: parses {@code limit} (1..100, default 20) and {@code cursor}.
     *
     * @param limitRaw  raw limit or null
     * @param cursorRaw raw cursor or null
     * @param scope     listing the cursor must belong to
     * @return the request
     */
    public PageRequest parse(String limitRaw, String cursorRaw, String scope) {
        int limit = DEFAULT_LIMIT;
        if (limitRaw != null) {
            try {
                limit = Integer.parseInt(limitRaw);
            } catch (NumberFormatException e) {
                throw ApiException.malformedParameter("limit");
            }
            if (limit < 1 || limit > MAX_LIMIT) {
                throw ApiException.malformedParameter("limit");
            }
        }
        if (cursorRaw == null) {
            return new PageRequest(limit, List.of());
        }
        return new PageRequest(limit, decode(cursorRaw, scope));
    }

    /**
     * Encodes the keyset position of a row.
     *
     * @param scope  listing
     * @param values keyset values
     * @return the opaque cursor
     */
    public String encode(String scope, Object... values) {
        StringBuilder payload = new StringBuilder("v1|").append(scope);
        for (Object value : values) {
            payload.append('|').append(value);
        }
        byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        return b64.encodeToString(bytes) + "." + b64.encodeToString(sign(bytes));
    }

    /**
     * Builds a page from {@code limit + 1} fetched rows.
     *
     * @param rows    fetched rows (at most limit + 1)
     * @param limit   page size
     * @param keyset  keyset values of a row
     * @param scope   listing
     * @param <R>     row type
     * @return the rows of the page and the cursor of the next one
     */
    public <R> Page<R> page(List<R> rows, int limit, java.util.function.Function<R, Object[]> keyset, String scope) {
        if (rows.size() <= limit) {
            return new Page<>(List.copyOf(rows), null);
        }
        List<R> data = List.copyOf(rows.subList(0, limit));
        return new Page<>(data, encode(scope, keyset.apply(data.get(limit - 1))));
    }

    private List<String> decode(String cursor, String scope) {
        if (cursor.isEmpty() || cursor.length() > MAX_LENGTH) {
            throw invalid();
        }
        int dot = cursor.indexOf('.');
        if (dot <= 0 || dot != cursor.lastIndexOf('.')) {
            throw invalid();
        }
        byte[] payload;
        byte[] signature;
        try {
            payload = Base64.getUrlDecoder().decode(cursor.substring(0, dot));
            signature = Base64.getUrlDecoder().decode(cursor.substring(dot + 1));
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String canonical = b64.encodeToString(payload) + "." + b64.encodeToString(signature);
        if (!canonical.equals(cursor) || !MessageDigest.isEqual(sign(payload), signature)) {
            throw invalid();
        }
        List<String> parts = new ArrayList<>(Arrays.asList(new String(payload, StandardCharsets.UTF_8).split("\\|", -1)));
        if (parts.size() < 2 || !parts.get(0).equals("v1") || !parts.get(1).equals(scope)) {
            throw invalid();
        }
        return List.copyOf(parts.subList(2, parts.size()));
    }

    private byte[] sign(byte[] payload) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(key, HMAC));
            return Arrays.copyOf(mac.doFinal(payload), 16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException invalid() {
        return ApiException.of(ProblemCode.INVALID_CURSOR);
    }
}
