package dev.aforo.application.port;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The OpenAPI contract as the web layer needs it: the route table and the document itself. */
public interface ApiContract {

    /**
     * A path template of the contract and the methods it declares.
     *
     * @param template path template, e.g. {@code /api/v1/orgs/{orgId}}
     * @param methods  declared methods, upper case
     */
    record Route(String template, Set<String> methods) {

        /** @return declared methods in a stable order, for the {@code Allow} header */
        public String allow() {
            List<String> order = List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE");
            return String.join(", ", order.stream().filter(methods::contains).toList());
        }
    }

    /**
     * @param path request path
     * @return the most specific route whose template matches the path
     */
    Optional<Route> match(String path);

    /** @return the contract as JSON ({@code /openapi.json}) */
    byte[] openApiJson();
}
