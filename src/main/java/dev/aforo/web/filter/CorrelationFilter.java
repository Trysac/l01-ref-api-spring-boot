package dev.aforo.web.filter;

import dev.aforo.application.ProblemCode;
import dev.aforo.web.support.ProblemWriter;
import dev.aforo.web.support.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * First filter (spec §3.7): echoes or generates {@code X-Request-Id}, takes the trace id from a
 * valid W3C {@code traceparent} (or generates one), negotiates the problem language from
 * {@code Accept-Language} (RN-14) and sets {@code X-Content-Type-Options: nosniff}.
 */
public class CorrelationFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(CorrelationFilter.class);

    private static final Pattern TRACEPARENT =
            Pattern.compile("^[0-9a-f]{2}-([0-9a-f]{32})-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final Pattern REQUEST_ID = Pattern.compile("^[\\x21-\\x7e]{1,128}$");
    private static final String ZERO_TRACE = "0".repeat(32);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProblemWriter problems;
    private final Supplier<String> currentTraceId;

    /**
     * @param problems       renders a catalog problem when a later filter fails (review a8)
     * @param currentTraceId trace id of the current tracing span, or null without tracing
     */
    public CorrelationFilter(ProblemWriter problems, Supplier<String> currentTraceId) {
        this.problems = problems;
        this.currentTraceId = currentTraceId;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = request.getHeader("X-Request-Id");
        if (requestId == null || !REQUEST_ID.matcher(requestId).matches()) {
            requestId = UUID.randomUUID().toString();
        }
        String traceId = traceId(request.getHeader("traceparent"), currentTraceId.get());
        request.setAttribute(RequestContext.REQUEST_ID, requestId);
        request.setAttribute(RequestContext.TRACE_ID, traceId);
        request.setAttribute(RequestContext.LANGUAGE, language(request.getHeader("Accept-Language")));
        response.setHeader("X-Request-Id", requestId);
        response.setHeader("X-Content-Type-Options", "nosniff");
        MDC.put("requestId", requestId);
        MDC.put("traceId", traceId);
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            LOG.error("unexpected failure on {} {}", request.getMethod(), request.getRequestURI(), e);
            if (response.isCommitted()) {
                throw e;
            }
            response.reset();
            response.setHeader("X-Request-Id", requestId);
            response.setHeader("X-Content-Type-Options", "nosniff");
            problems.write(request, response, ProblemCode.INTERNAL_ERROR, null, List.of());
        } finally {
            MDC.remove("requestId");
            MDC.remove("traceId");
        }
    }

    /**
     * @param traceparent header value or null
     * @param spanTraceId trace id of the tracing span of this request (OpenTelemetry), or null
     * @return the trace id of a valid header, else the span's, else a fresh random one
     */
    static String traceId(String traceparent, String spanTraceId) {
        if (traceparent != null) {
            var matcher = TRACEPARENT.matcher(traceparent.trim());
            if (matcher.matches() && !matcher.group(1).equals(ZERO_TRACE) && !traceparent.startsWith("ff")) {
                return matcher.group(1);
            }
        }
        if (spanTraceId != null && spanTraceId.matches("^[0-9a-f]{32}$") && !spanTraceId.equals(ZERO_TRACE)) {
            return spanTraceId;
        }
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /**
     * Ranks {@code Accept-Language} by quality (RN-14, RFC 9110 §12.5.4): the supported tag
     * ({@code es}, {@code en}; region subtags map to the base) with the highest {@code q} wins,
     * equal {@code q} keeps header order, {@code q=0} or an invalid {@code q} excludes a tag,
     * and the default is {@code en}.
     *
     * @param header Accept-Language or null
     * @return {@code es} or {@code en}
     */
    static String language(String header) {
        if (header == null) {
            return "en";
        }
        String best = "en";
        double bestQ = 0;
        for (String part : header.split(",")) {
            String[] pieces = part.trim().split(";");
            String primary = pieces[0].trim().toLowerCase(Locale.ROOT).split("-")[0];
            double q = 1;
            for (int i = 1; i < pieces.length; i++) {
                String param = pieces[i].trim().toLowerCase(Locale.ROOT);
                if (param.startsWith("q=")) {
                    try {
                        q = Double.parseDouble(param.substring(2));
                    } catch (NumberFormatException e) {
                        q = 0;
                    }
                }
            }
            if ((primary.equals("es") || primary.equals("en")) && q > 0 && q <= 1 && q > bestQ) {
                best = primary;
                bestQ = q;
            }
        }
        return best;
    }
}
