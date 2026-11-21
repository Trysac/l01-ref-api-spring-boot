package dev.aforo.application;

/**
 * Conditional request rules (spec §3.4, RN-09). The header length is a 400 check; the match
 * itself is evaluated after the body is valid (428/412 come after 422).
 */
public final class Preconditions {

    private static final int MAX_LENGTH = 128;

    private Preconditions() {
    }

    /**
     * 400 phase: a present conditional header must be 1..128 characters.
     *
     * @param header header name, for the error
     * @param value  raw value or null
     */
    public static void checkHeaderShape(String header, String value) {
        if (value != null && (value.isBlank() || value.length() > MAX_LENGTH)) {
            throw ApiException.malformedParameter(header);
        }
    }

    /**
     * 428/412 phase of {@code If-Match}: missing is {@code precondition-required}, a value that
     * does not match the current strong ETag is {@code precondition-failed}.
     *
     * @param ifMatch raw header value or null
     * @param current current ETag
     */
    public static void requireIfMatch(String ifMatch, String current) {
        if (ifMatch == null) {
            throw ApiException.of(ProblemCode.PRECONDITION_REQUIRED);
        }
        if (!matches(ifMatch, current, false)) {
            throw ApiException.of(ProblemCode.PRECONDITION_FAILED);
        }
    }

    /**
     * {@code If-None-Match}: true when the client already holds the current representation.
     *
     * @param ifNoneMatch raw header value or null
     * @param current     current ETag
     * @return true when a {@code 304} applies
     */
    public static boolean notModified(String ifNoneMatch, String current) {
        return ifNoneMatch != null && matches(ifNoneMatch, current, true);
    }

    private static boolean matches(String header, String current, boolean weak) {
        for (String candidate : header.split(",")) {
            String tag = candidate.trim();
            if (tag.equals("*")) {
                return true;
            }
            if (weak && tag.startsWith("W/")) {
                tag = tag.substring(2);
            }
            if (tag.equals(current)) {
                return true;
            }
        }
        return false;
    }
}
