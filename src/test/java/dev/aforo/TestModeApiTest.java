package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Json;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** Test mode (spec §3.9): reset, fingerprint, bulk users. */
class TestModeApiTest extends ApiTestSupport {

    @Test
    void fingerprintAfterResetEqualsTheSeedBlock() throws IOException {
        JsonNode expected;
        try (InputStream in = new ClassPathResource("aforo/seed-v1.json").getInputStream()) {
            expected = Json.MAPPER.readTree(in).path("fingerprint");
        }
        assertThat(get("/__test__/fingerprint", null).json()).isEqualTo(expected);
    }

    @Test
    void resetDiscardsDataAndRefreshTokens() {
        String emma = login("emma");
        assertThat(post("/api/v1/orgs", emma, "{\"name\":\"Temp\",\"slug\":\"temp-org\"}").status()).isEqualTo(201);
        Reply pair = post("/api/v1/auth/login", null, "{\"email\":\"emma@aforo.example\",\"password\":\"" + PASSWORD + "\"}");
        String refresh = pair.json().path("refreshToken").asText();
        assertThat(get("/__test__/fingerprint", null).json().path("counts").path("organizations").asInt()).isEqualTo(4);

        assertThat(post("/__test__/reset", null, null).status()).isEqualTo(204);

        assertThat(get("/__test__/fingerprint", null).json().path("counts").path("organizations").asInt()).isEqualTo(3);
        assertThat(post("/api/v1/auth/refresh", null, "{\"refreshToken\":\"" + refresh + "\"}").status()).isEqualTo(401);
    }

    @Test
    void bulkUsersGetMembershipsAndWorkingTokens() {
        Reply reply = post("/__test__/users", null,
                "{\"orgId\":\"" + NORTHWIND + "\",\"count\":3,\"emailPrefix\":\"race\"}");
        assertThat(reply.status()).isEqualTo(201);
        assertThat(reply.header("Cache-Control")).isEqualTo("no-store");
        JsonNode users = reply.json().path("users");
        assertThat(users).hasSize(3);
        assertThat(users.get(0).path("email").asText()).isEqualTo("race-001@aforo.example");
        assertThat(users.get(2).path("email").asText()).isEqualTo("race-003@aforo.example");
        String token = users.get(1).path("accessToken").asText();
        JsonNode me = get("/api/v1/me", token).json();
        assertThat(me.path("memberships").get(0).path("orgId").asText()).isEqualTo(NORTHWIND);
        assertThat(me.path("memberships").get(0).path("role").asText()).isEqualTo("member");
        assertThat(post("/api/v1/auth/login", null,
                "{\"email\":\"race-001@aforo.example\",\"password\":\"" + PASSWORD + "\"}").status()).isEqualTo(200);
    }

    @Test
    void bulkUsersRejectTakenEmailsUnknownOrgsAndInvalidBodies() {
        String body = "{\"orgId\":\"" + NORTHWIND + "\",\"count\":1,\"emailPrefix\":\"dup\",\"role\":\"staff\"}";
        assertThat(post("/__test__/users", null, body).status()).isEqualTo(201);
        assertThat(post("/__test__/users", null, body).code()).isEqualTo("email-taken");
        assertThat(post("/__test__/users", null,
                "{\"orgId\":\"00000000-0000-4000-8000-000000000000\",\"count\":1,\"emailPrefix\":\"x\"}").status())
                .isEqualTo(404);
        assertThat(post("/__test__/users", null, "{\"orgId\":\"" + NORTHWIND + "\",\"count\":0,\"emailPrefix\":\"x\"}")
                .code()).isEqualTo("validation-failed");
    }
}
