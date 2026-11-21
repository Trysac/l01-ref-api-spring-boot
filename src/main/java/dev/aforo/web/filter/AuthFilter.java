package dev.aforo.web.filter;

import dev.aforo.application.Authenticator;
import dev.aforo.application.Caller;
import dev.aforo.application.ProblemCode;
import dev.aforo.application.port.RateLimiter;
import dev.aforo.application.port.RuntimeSettings;
import dev.aforo.application.port.ApiContract;
import dev.aforo.web.support.ProblemWriter;
import dev.aforo.web.support.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Third filter: step 1 of the precedence (spec §3.1) and the rate limits (spec §3.5). Every
 * {@code /api/v1} route except register, login, refresh and the iCal feed needs a valid ES256
 * access token ({@code 401} with {@code WWW-Authenticate: Bearer}); authenticated requests count
 * against the {@code user} policy and the three public auth routes against their per-IP policy.
 * {@code addMember} also counts against {@code invite} right after {@code user} (spec 2.0, RN-15),
 * so every request counts whatever its outcome; both policies are listed in the headers.
 */
public class AuthFilter extends OncePerRequestFilter {

    private static final Map<String, String> PUBLIC_POLICIES = Map.of(
            "/api/v1/auth/login", "login",
            "/api/v1/auth/register", "register",
            "/api/v1/auth/refresh", "refresh");
    private static final String CALENDAR = "/api/v1/orgs/{orgId}/calendar.ics";
    private static final String ADD_MEMBER = "/api/v1/orgs/{orgId}/members";

    private final Authenticator authenticator;
    private final RateLimiter limiter;
    private final RuntimeSettings runtime;
    private final ProblemWriter problems;

    /**
     * @param authenticator access token verifier
     * @param limiter  rate limiter
     * @param runtime  trusted proxies
     * @param problems problem writer
     */
    public AuthFilter(Authenticator authenticator, RateLimiter limiter, RuntimeSettings runtime,
                      ProblemWriter problems) {
        this.authenticator = authenticator;
        this.limiter = limiter;
        this.runtime = runtime;
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Object attribute = request.getAttribute(RoutingFilter.ROUTE);
        if (!(attribute instanceof ApiContract.Route route) || !route.template().startsWith("/api/v1/")) {
            chain.doFilter(request, response);
            return;
        }
        String publicPolicy = PUBLIC_POLICIES.get(route.template());
        if (publicPolicy != null) {
            if (limit(request, response, publicPolicy, ClientAddress.of(request, runtime.trustedProxies()))) {
                chain.doFilter(request, response);
            }
            return;
        }
        if (route.template().equals(CALENDAR)) {
            chain.doFilter(request, response);
            return;
        }
        Optional<UUID> subject = bearer(request).flatMap(authenticator::authenticate);
        if (subject.isEmpty()) {
            problems.write(request, response, ProblemCode.UNAUTHORIZED, null, List.of());
            return;
        }
        String user = subject.get().toString();
        RateLimiter.Decision decision = limiter.hit("user", user);
        List<RateLimiter.Decision> decisions = decision.allowed() && route.template().equals(ADD_MEMBER)
                && "POST".equals(request.getMethod()) ? List.of(decision, limiter.hit("invite", user))
                : List.of(decision);
        if (!limit(request, response, decisions)) {
            return;
        }
        request.setAttribute(RequestContext.CALLER, new Caller(subject.get(), RequestContext.traceId(request)));
        chain.doFilter(request, response);
    }

    private boolean limit(HttpServletRequest request, HttpServletResponse response, String policy, String key)
            throws IOException {
        return limit(request, response, List.of(limiter.hit(policy, key)));
    }

    /** Sets the RateLimit headers of every counted policy (structured lists) and answers 429 for the first exceeded. */
    private boolean limit(HttpServletRequest request, HttpServletResponse response,
                          List<RateLimiter.Decision> decisions) throws IOException {
        response.setHeader("RateLimit-Policy", String.join(", ", decisions.stream()
                .map(d -> "\"%s\";q=%d;w=%d".formatted(d.policy(), d.quota(), d.windowSeconds())).toList()));
        response.setHeader("RateLimit", String.join(", ", decisions.stream()
                .map(d -> "\"%s\";r=%d;t=%d".formatted(d.policy(), d.remaining(), d.resetSeconds())).toList()));
        for (RateLimiter.Decision decision : decisions) {
            if (!decision.allowed()) {
                response.setHeader("Retry-After", Integer.toString(decision.resetSeconds()));
                problems.write(request, response, ProblemCode.RATE_LIMITED, null, List.of());
                return false;
            }
        }
        return true;
    }

    private static Optional<String> bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || header.length() < 8 || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return Optional.empty();
        }
        String token = header.substring(7).trim();
        return token.isEmpty() ? Optional.empty() : Optional.of(token);
    }
}
