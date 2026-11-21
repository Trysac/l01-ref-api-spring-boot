package dev.aforo.web.filter;

import dev.aforo.application.ProblemCode;
import dev.aforo.infrastructure.config.AforoRuntime;
import dev.aforo.infrastructure.contract.ContractDocument;
import dev.aforo.web.support.ProblemWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Second filter: the contract route table decides before any other check (spec §3.1). An
 * unknown path is {@code 404}; a known path with an undeclared method is {@code 405} with the
 * declared methods in {@code Allow}; test-mode paths do not exist without test mode. Then the
 * body is buffered with a 64 KiB limit ({@code 413}, spec §3.5).
 */
public class RoutingFilter extends OncePerRequestFilter {

    /** Maximum request body size. */
    public static final int MAX_BODY = 64 * 1024;

    /** Request attribute holding the matched route. */
    public static final String ROUTE = "aforo.route";

    private final ContractDocument contract;
    private final AforoRuntime runtime;
    private final ProblemWriter problems;

    /**
     * @param contract route table
     * @param runtime  test mode switch
     * @param problems problem writer
     */
    public RoutingFilter(ContractDocument contract, AforoRuntime runtime, ProblemWriter problems) {
        this.contract = contract;
        this.runtime = runtime;
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        Optional<ContractDocument.Route> route = contract.match(path);
        if (route.isEmpty() || route.get().template().startsWith("/__test__/") && !runtime.testMode()) {
            problems.write(request, response, ProblemCode.NOT_FOUND, null, List.of());
            return;
        }
        String method = request.getMethod();
        boolean declared = route.get().methods().contains(method)
                || method.equals("HEAD") && route.get().methods().contains("GET");
        if (!declared) {
            response.setHeader("Allow", ContractDocument.allow(route.get()));
            problems.write(request, response, ProblemCode.METHOD_NOT_ALLOWED, null, List.of());
            return;
        }
        request.setAttribute(ROUTE, route.get());
        if (request.getContentLengthLong() > MAX_BODY) {
            problems.write(request, response, ProblemCode.PAYLOAD_TOO_LARGE, null, List.of());
            return;
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) {
            problems.write(request, response, ProblemCode.PAYLOAD_TOO_LARGE, null, List.of());
            return;
        }
        chain.doFilter(new BufferedBodyRequest(request, body), response);
    }

    /** A request whose body was read once and is replayed from memory. */
    static final class BufferedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        BufferedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            InputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    try {
                        return in.available() == 0;
                    } catch (IOException e) {
                        return true;
                    }
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public int read() throws IOException {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    return in.read(b, off, len);
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(new ByteArrayInputStream(body), StandardCharsets.UTF_8));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
