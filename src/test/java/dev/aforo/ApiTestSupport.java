package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Json;
import jakarta.servlet.Filter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Base of the HTTP-level tests: the whole application in test mode with the frozen clock of
 * the conformance suite, driven through MockMvc with the real filter chain, reset to the seed
 * before every test. With {@code AFORO_TEST_DB=postgres} the same tests run on PostgreSQL 18
 * (Testcontainers, Docker phase D1) instead of H2.
 */
@ContextConfiguration(initializers = PostgresContainer.OptIn.class)
@SpringBootTest(properties = {
    "aforo.test-mode=true",
    "aforo.clock-fixed=2027-03-01T12:00:00Z",
    "server.address=127.0.0.1"
})
public abstract class ApiTestSupport {

    protected static final String PASSWORD = "Aforo-Demo-2027!";
    protected static final String NORTHWIND = "a35371ea-7ea7-5fdc-8683-300fcba5912f";
    protected static final String ATENEO = "f1b7778d-b94c-573d-8750-605d007ae647";
    protected static final String CASA = "42d0099e-8156-5656-bdf9-f2a8e408948a";
    protected static final String AVA_ID = "03bc09ee-af08-52ea-bc79-97bf730adc11";
    protected static final String EMMA_ID = "007cb68e-f694-53c2-be80-0f28877de9d1";
    protected static final String LIAM_ID = "255cc012-1058-56bd-b5ff-c381486e5c50";
    protected static final String LUCIA_ID = "de0aaa2b-2b79-559d-8ad4-436e5abd3ecb";
    protected static final String EVENT_OPEN = "9cf1602c-0b2c-5d8e-850c-e56e465f0a54";
    protected static final String EVENT_OPEN_WAITLIST = "81f30e58-7d5e-5531-a45d-a22a89c7f404";
    protected static final String EVENT_FULL = "9cb307b4-46ce-5774-99f6-76b50b4d199d";
    protected static final String EVENT_DRAFT = "6ab45d5f-31fd-505b-9344-c16bcb85b49b";
    protected static final String EVENT_CANCELLED = "cb0e22b8-6031-5865-a534-65852ca02248";
    protected static final String EVENT_FINISHED = "fee44893-67be-570b-8bf2-8bfa6ae801a2";
    protected static final String EVENT_ATENEO = "13ef995a-3d5f-5aa3-82e5-4455230e9bca";
    protected static final String VENUE_HALL = "5c5980fc-f034-5033-8192-55b686085fc5";
    protected static final String VENUE_LAB = "60392f20-5c86-58f2-9eb1-74898fd02ed9";
    protected static final String TYPE_BASE = "https://github.com/Trysac/r1-aforo-spec/blob/main/docs/problems.md#";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private List<FilterRegistrationBean<?>> registrations;

    protected MockMvc mvc;

    @BeforeEach
    void setUpMockMvc() {
        Filter[] filters = registrations.stream()
                .sorted(Comparator.comparingInt(FilterRegistrationBean::getOrder))
                .map(FilterRegistrationBean::getFilter)
                .toArray(Filter[]::new);
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(filters).build();
        assertThat(call(HttpMethod.POST, "/__test__/reset", null, null).status()).isEqualTo(204);
    }

    /**
     * A completed exchange.
     *
     * @param response the MockMvc response
     */
    protected record Reply(MockHttpServletResponse response) {

        /** @return HTTP status */
        public int status() {
            return response.getStatus();
        }

        /** @return the body as JSON */
        public JsonNode json() {
            try {
                return Json.MAPPER.readTree(response.getContentAsString(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /**
         * @param name header
         * @return its value
         */
        public String header(String name) {
            return response.getHeader(name);
        }

        /** @return the problem code */
        public String code() {
            return json().path("code").asText();
        }

        /** @return the raw body */
        public String body() {
            try {
                return response.getContentAsString(StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /**
     * @param method  method
     * @param path    path (may contain a query)
     * @param token   bearer token or null
     * @param body    JSON body or null
     * @param headers extra headers as name, value pairs
     * @return the reply
     */
    protected Reply call(HttpMethod method, String path, String token, String body, String... headers) {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8));
        }
        for (int i = 0; i + 1 < headers.length; i += 2) {
            request.header(headers[i], headers[i + 1]);
        }
        try {
            return new Reply(mvc.perform(request).andReturn().getResponse());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected Reply get(String path, String token, String... headers) {
        return call(HttpMethod.GET, path, token, null, headers);
    }

    protected Reply post(String path, String token, String body, String... headers) {
        return call(HttpMethod.POST, path, token, body, headers);
    }

    protected Reply patch(String path, String token, String body, String... headers) {
        return call(HttpMethod.PATCH, path, token, body, headers);
    }

    protected Reply delete(String path, String token, String... headers) {
        return call(HttpMethod.DELETE, path, token, null, headers);
    }

    /**
     * @param user seed user key, e.g. {@code ava}
     * @return an access token
     */
    protected String login(String user) {
        Reply reply = post("/api/v1/auth/login", null,
                "{\"email\":\"" + user + "@aforo.example\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(reply.status()).as(reply.body()).isEqualTo(200);
        return reply.json().path("accessToken").asText();
    }

    /**
     * @param orgId organization
     * @return {@code /api/v1/orgs/<orgId>}
     */
    protected static String org(String orgId) {
        return "/api/v1/orgs/" + orgId;
    }
}
