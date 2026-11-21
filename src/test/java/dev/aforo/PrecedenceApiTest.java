package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** Error precedence of spec §3.1: 405, 401, 404, 403, 400, 422, 428/412, 409; plus 413. */
class PrecedenceApiTest extends ApiTestSupport {

    @Test
    void undeclaredMethodIs405WithAllowBeforeAuthentication() {
        Reply reply = call(HttpMethod.PUT, org(NORTHWIND) + "/venues", null, "{\"name\":\"x\"}");
        assertThat(reply.status()).isEqualTo(405);
        assertThat(reply.code()).isEqualTo("method-not-allowed");
        assertThat(reply.header("Allow")).isEqualTo("GET, POST");
        assertThat(delete("/api/v1/me", login("ava")).header("Allow")).isEqualTo("GET");
    }

    @Test
    void unknownPathIs404() {
        assertThat(get("/api/v1/does-not-exist", login("ava")).code()).isEqualTo("not-found");
        assertThat(get("/actuator/health", null).status()).isEqualTo(404);
    }

    @Test
    void unauthorizedWinsOverNotFound() {
        assertThat(get(org(ATENEO) + "/events/" + EVENT_ATENEO, null).code()).isEqualTo("unauthorized");
    }

    @Test
    void notFoundWinsOverForbiddenAndBadRequest() {
        String emma = login("emma");
        assertThat(post(org(NORTHWIND) + "/events/00000000-0000-4000-8000-0000000000ee/publish", emma, null).code())
                .isEqualTo("not-found");
        assertThat(post(org(NORTHWIND) + "/events/" + EVENT_DRAFT + "/publish", emma, null).code())
                .isEqualTo("not-found");
        assertThat(get(org(ATENEO) + "/members?limit=0", login("ava")).code()).isEqualTo("not-found");
        assertThat(get(org("not-a-uuid"), emma).code()).isEqualTo("not-found");
    }

    @Test
    void forbiddenWinsOverBadRequestAndPreconditions() {
        String noah = login("noah");
        assertThat(patch(org(NORTHWIND) + "/events/" + EVENT_OPEN, noah, "{\"title\":\"x\"}").code())
                .isEqualTo("forbidden");
        assertThat(get(org(NORTHWIND) + "/members?cursor=bogus", login("emma")).code()).isEqualTo("forbidden");
    }

    @Test
    void badRequestWinsOverValidation() {
        String ava = login("ava");
        Reply reply = patch(org(NORTHWIND) + "/events/" + EVENT_OPEN, ava, "{\"capacity\":", "If-Match", "\"x\"");
        assertThat(reply.code()).isEqualTo("malformed-request");
        assertThat(patch(org(NORTHWIND) + "/events/" + EVENT_OPEN, ava, "{\"capacity\":0}", "If-Match", "x".repeat(129))
                .code()).isEqualTo("malformed-request");
    }

    @Test
    void validationWinsOverPreconditionsAndPreconditionsOverConflicts() {
        String ava = login("ava");
        String path = org(NORTHWIND) + "/events/" + EVENT_OPEN;
        assertThat(patch(path, ava, "{\"capacity\":0}").code()).isEqualTo("validation-failed");
        assertThat(patch(path, ava, "{\"capacity\":0}", "If-Match", "\"0000000000000000\"").code())
                .isEqualTo("validation-failed");
        assertThat(patch(path, ava, "{\"capacity\":1}").code()).isEqualTo("precondition-required");
        assertThat(patch(path, ava, "{\"capacity\":1}", "If-Match", "\"0000000000000000\"").code())
                .isEqualTo("precondition-failed");
        String etag = get(path, ava).header("ETag");
        assertThat(patch(path, ava, "{\"capacity\":1}", "If-Match", etag).code()).isEqualTo("capacity-below-taken");
    }

    @Test
    void bodiesOver64KibAre413() {
        String big = "{\"name\":\"" + "x".repeat(70 * 1024) + "\",\"slug\":\"big\"}";
        Reply reply = post("/api/v1/orgs", login("ava"), big);
        assertThat(reply.status()).isEqualTo(413);
        assertThat(reply.code()).isEqualTo("payload-too-large");
    }
}
