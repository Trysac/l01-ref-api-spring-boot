package dev.aforo.infrastructure.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import dev.aforo.application.Json;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * The OpenAPI contract copied into the application ({@code classpath:aforo/openapi.yaml}, kept
 * identical to the pinned spec by the {@code checkContract} Gradle task). It drives the route
 * table (404 / 405 with {@code Allow}), the JSON Schemas of request bodies and
 * {@code /openapi.json}.
 */
@Component
public class ContractDocument {

    /** Location of the contract inside the application. */
    public static final String OPENAPI = "aforo/openapi.yaml";

    private static final Set<String> HTTP_METHODS = Set.of("get", "put", "post", "delete", "options", "head",
            "patch", "trace");

    private final JsonNode document;
    private final byte[] json;
    private final List<Route> routes;

    /**
     * A path template of the contract and the methods it declares.
     *
     * @param template path template, e.g. {@code /api/v1/orgs/{orgId}}
     * @param pattern  compiled matcher
     * @param methods  declared methods, upper case, in document order
     * @param literals number of literal characters (more specific templates win)
     */
    public record Route(String template, Pattern pattern, Set<String> methods, int literals) {
    }

    /** Loads the contract from the classpath. */
    public ContractDocument() {
        ObjectMapper yaml = new ObjectMapper(new YAMLFactory());
        try (InputStream in = new ClassPathResource(OPENAPI).getInputStream()) {
            this.document = yaml.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + OPENAPI, e);
        }
        this.json = Json.bytes(document);
        this.routes = buildRoutes(document.path("paths"));
    }

    /** @return the contract as JSON bytes ({@code /openapi.json}) */
    public byte[] json() {
        return json.clone();
    }

    /** @return {@code components.schemas} */
    public JsonNode schemas() {
        return document.path("components").path("schemas");
    }

    /**
     * @param path request path
     * @return the most specific route whose template matches the path
     */
    public Optional<Route> match(String path) {
        for (Route route : routes) {
            if (route.pattern().matcher(path).matches()) {
                return Optional.of(route);
            }
        }
        return Optional.empty();
    }

    private static List<Route> buildRoutes(JsonNode paths) {
        List<Route> result = new ArrayList<>();
        for (Map.Entry<String, JsonNode> entry : paths.properties()) {
            Set<String> methods = new LinkedHashSet<>();
            entry.getValue().fieldNames().forEachRemaining(name -> {
                if (HTTP_METHODS.contains(name)) {
                    methods.add(name.toUpperCase(Locale.ROOT));
                }
            });
            String template = entry.getKey();
            StringBuilder regex = new StringBuilder();
            int literals = 0;
            int i = 0;
            while (i < template.length()) {
                int open = template.indexOf('{', i);
                if (open < 0) {
                    regex.append(Pattern.quote(template.substring(i)));
                    literals += template.length() - i;
                    break;
                }
                regex.append(Pattern.quote(template.substring(i, open))).append("[^/]+");
                literals += open - i;
                i = template.indexOf('}', open) + 1;
            }
            result.add(new Route(template, Pattern.compile(regex.toString()), Set.copyOf(methods), literals));
        }
        result.sort(Comparator.comparingInt(Route::literals).reversed());
        return List.copyOf(result);
    }

    /**
     * Declared methods of a route in a stable order for the {@code Allow} header.
     *
     * @param route route
     * @return comma-separated methods
     */
    public static String allow(Route route) {
        List<String> order = List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE");
        return String.join(", ", order.stream().filter(route.methods()::contains).toList());
    }
}
