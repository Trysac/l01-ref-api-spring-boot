package dev.aforo.web.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import dev.aforo.application.FieldError;
import dev.aforo.application.Json;
import dev.aforo.application.ProblemCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Writes RFC 9457 problems from the catalog {@code classpath:aforo/problems.yaml}: {@code type}
 * = typeBase + code, localized {@code title} (RN-14) with {@code Content-Language},
 * {@code instance} = request path, {@code traceId}, and {@code errors} for field failures.
 */
@Component
public class ProblemWriter {

    /** Media type of problem responses. */
    public static final String PROBLEM_JSON = "application/problem+json";

    private final String typeBase;
    private final Map<String, Map<String, String>> titles = new HashMap<>();

    /** Loads the catalog. */
    public ProblemWriter() {
        try (InputStream in = new ClassPathResource("aforo/problems.yaml").getInputStream()) {
            JsonNode catalog = new ObjectMapper(new YAMLFactory()).readTree(in);
            this.typeBase = catalog.path("typeBase").asText();
            for (JsonNode problem : catalog.path("problems")) {
                titles.put(problem.path("code").asText(), Map.of(
                        "en", problem.path("title").path("en").asText(),
                        "es", problem.path("title").path("es").asText()));
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read the problem catalog", e);
        }
        for (ProblemCode code : ProblemCode.values()) {
            if (!titles.containsKey(code.code())) {
                throw new IllegalStateException("problem " + code.code() + " is not in problems.yaml");
            }
        }
    }

    /**
     * @param request  request
     * @param response response (must not be committed)
     * @param problem  problem
     * @param detail   detail or null
     * @param errors   field errors
     * @throws IOException on write failure
     */
    public void write(HttpServletRequest request, HttpServletResponse response, ProblemCode problem, String detail,
                      List<FieldError> errors) throws IOException {
        byte[] bytes = render(request, problem, detail, errors);
        response.setStatus(problem.status());
        response.setContentType(PROBLEM_JSON);
        response.setHeader("Content-Language", RequestContext.language(request));
        if (problem.status() == 401) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        response.setContentLength(bytes.length);
        response.getOutputStream().write(bytes);
        response.flushBuffer();
    }

    /**
     * Renders a problem body without writing it (recorded idempotent 409s, RN-05).
     *
     * @param request request
     * @param problem problem
     * @param detail  detail or null
     * @param errors  field errors
     * @return JSON bytes
     */
    public byte[] render(HttpServletRequest request, ProblemCode problem, String detail, List<FieldError> errors) {
        String language = RequestContext.language(request);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", typeBase + problem.code());
        body.put("title", titles.get(problem.code()).get(language));
        body.put("status", problem.status());
        if (detail != null) {
            body.put("detail", detail);
        }
        body.put("instance", request.getRequestURI());
        body.put("code", problem.code());
        if (!errors.isEmpty()) {
            List<Map<String, String>> list = new ArrayList<>();
            for (FieldError error : errors) {
                list.add(Map.of("field", error.field(), "message", "es".equals(language) ? error.es() : error.en()));
            }
            body.put("errors", list);
        }
        body.put("traceId", RequestContext.traceId(request));
        return Json.bytes(body);
    }
}
