package dev.aforo.web.support;

import dev.aforo.application.ApiException;
import dev.aforo.application.Caller;
import dev.aforo.application.ProblemCode;
import jakarta.servlet.http.HttpServletRequest;

/** Request attributes set by the filters: request id, trace id, problem language and caller. */
public final class RequestContext {

    /** {@code X-Request-Id} of the request (echoed or generated). */
    public static final String REQUEST_ID = "aforo.requestId";
    /** W3C trace id (from {@code traceparent} or generated). */
    public static final String TRACE_ID = "aforo.traceId";
    /** Negotiated problem language, {@code es} or {@code en}. */
    public static final String LANGUAGE = "aforo.language";
    /** Authenticated {@link Caller}. */
    public static final String CALLER = "aforo.caller";

    private RequestContext() {
    }

    /**
     * @param request request
     * @return the trace id
     */
    public static String traceId(HttpServletRequest request) {
        Object value = request.getAttribute(TRACE_ID);
        return value == null ? "00000000000000000000000000000000" : value.toString();
    }

    /**
     * @param request request
     * @return {@code es} or {@code en}
     */
    public static String language(HttpServletRequest request) {
        Object value = request.getAttribute(LANGUAGE);
        return value == null ? "en" : value.toString();
    }

    /**
     * @param request request
     * @return the authenticated caller (the auth filter guarantees it on protected routes)
     */
    public static Caller caller(HttpServletRequest request) {
        Object value = request.getAttribute(CALLER);
        if (value instanceof Caller caller) {
            return caller;
        }
        throw ApiException.of(ProblemCode.UNAUTHORIZED);
    }
}
