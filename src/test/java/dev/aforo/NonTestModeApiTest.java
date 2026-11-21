package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import dev.aforo.application.port.BusinessClock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Without test mode the {@code /__test__} endpoints do not exist (spec §3.9), the fixed clock is
 * ignored (§3.8) and the demo accounts are not seeded (security review F-04).
 */
@SpringBootTest(properties = {
    "aforo.test-mode=false",
    "aforo.clock-fixed=2027-03-01T12:00:00Z",
    "spring.datasource.url=jdbc:h2:mem:aforo-nontest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
            + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
class NonTestModeApiTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private List<FilterRegistrationBean<?>> registrations;

    @Autowired
    private BusinessClock clock;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(registrations.stream()
                .sorted(Comparator.comparingInt(FilterRegistrationBean::getOrder))
                .map(FilterRegistrationBean::getFilter).toArray(jakarta.servlet.Filter[]::new)).build();
    }

    @Test
    void testEndpointsAreNotFound() throws Exception {
        assertThat(status(MockMvcRequestBuilders.post("/__test__/reset"))).isEqualTo(404);
        assertThat(status(MockMvcRequestBuilders.get("/__test__/fingerprint"))).isEqualTo(404);
        assertThat(status(MockMvcRequestBuilders.post("/__test__/users").contentType("application/json")
                .content("{}"))).isEqualTo(404);
        assertThat(status(MockMvcRequestBuilders.get("/__test__/reset"))).isEqualTo(404);
    }

    @Test
    void demoAccountsAreNotSeededAndTheFixedClockIsIgnored() throws Exception {
        var login = mvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/login").contentType("application/json")
                .content("{\"email\":\"ava@aforo.example\",\"password\":\"Aforo-Demo-2027!\"}")).andReturn().getResponse();
        assertThat(login.getStatus()).isEqualTo(401);
        assertThat(clock.now()).isNotEqualTo(Instant.parse("2027-03-01T12:00:00Z"));
    }

    private int status(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }
}
