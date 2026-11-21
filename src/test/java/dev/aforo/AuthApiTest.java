package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.Test;

/** Auth (spec §3.2, §3.5): register, login, refresh rotation, logout, token validation, rate limit. */
class AuthApiTest extends ApiTestSupport {

    private static final String REGISTER = "/api/v1/auth/register";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String REFRESH = "/api/v1/auth/refresh";

    @Test
    void registerReturnsATokenPairWithNoStore() {
        Reply reply = post(REGISTER, null,
                "{\"email\":\"new.user@aforo.example\",\"password\":\"Correct-Horse-12\",\"displayName\":\"New\",\"locale\":\"es\"}");
        assertThat(reply.status()).isEqualTo(201);
        assertThat(reply.header("Cache-Control")).isEqualTo("no-store");
        JsonNode body = reply.json();
        assertThat(body.path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(body.path("expiresIn").asInt()).isEqualTo(900);
        assertThat(body.path("user").path("locale").asText()).isEqualTo("es");
        assertThat(body.path("user").has("password")).isFalse();
        JsonNode me = get("/api/v1/me", body.path("accessToken").asText()).json();
        assertThat(me.path("email").asText()).isEqualTo("new.user@aforo.example");
        assertThat(me.path("memberships")).isEmpty();
    }

    @Test
    void registerRejectsTakenEmailsCaseInsensitively() {
        assertThat(post(REGISTER, null,
                "{\"email\":\"AVA@aforo.example\",\"password\":\"Correct-Horse-12\",\"displayName\":\"X\"}").code())
                .isEqualTo("email-taken");
    }

    @Test
    void registerValidatesTheBody() {
        Reply shortPassword = post(REGISTER, null,
                "{\"email\":\"s@aforo.example\",\"password\":\"short-pass1\",\"displayName\":\"S\"}");
        assertThat(shortPassword.status()).isEqualTo(422);
        assertThat(shortPassword.json().path("errors").get(0).path("field").asText()).isEqualTo("/password");
        assertThat(post(REGISTER, null,
                "{\"email\":\"e@aforo.example\",\"password\":\"Correct-Horse-12\",\"displayName\":\"E\",\"role\":\"owner\"}")
                .code()).isEqualTo("validation-failed");
        Reply malformed = post(REGISTER, null, "{\"email\": \"broken@aforo.example\",");
        assertThat(malformed.status()).isEqualTo(400);
        assertThat(malformed.code()).isEqualTo("malformed-request");
    }

    @Test
    void loginAnswersTheSameForWrongEmailOrPassword() {
        Reply ok = post(LOGIN, null, "{\"email\":\"Ava@Aforo.example\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.json().path("user").path("id").asText()).isEqualTo(AVA_ID);
        Reply wrongPassword = post(LOGIN, null, "{\"email\":\"ava@aforo.example\",\"password\":\"Wrong-Password-1\"}");
        Reply wrongEmail = post(LOGIN, null, "{\"email\":\"nobody@aforo.example\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(wrongPassword.code()).isEqualTo("invalid-credentials");
        assertThat(wrongEmail.code()).isEqualTo("invalid-credentials");
        assertThat(wrongEmail.json().path("title")).isEqualTo(wrongPassword.json().path("title"));
    }

    @Test
    void refreshRotatesAndReuseRevokesTheFamily() {
        String rt1 = post(LOGIN, null, "{\"email\":\"liam@aforo.example\",\"password\":\"" + PASSWORD + "\"}")
                .json().path("refreshToken").asText();
        Reply second = post(REFRESH, null, "{\"refreshToken\":\"" + rt1 + "\"}");
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.header("Cache-Control")).isEqualTo("no-store");
        String rt2 = second.json().path("refreshToken").asText();
        assertThat(rt2).isNotEqualTo(rt1);
        assertThat(get("/api/v1/me", second.json().path("accessToken").asText()).status()).isEqualTo(200);

        assertThat(post(REFRESH, null, "{\"refreshToken\":\"" + rt1 + "\"}").code()).isEqualTo("refresh-reused");
        assertThat(post(REFRESH, null, "{\"refreshToken\":\"" + rt2 + "\"}").code()).isEqualTo("unauthorized");
        assertThat(post(REFRESH, null, "{\"refreshToken\":\"this-token-was-never-issued\"}").code())
                .isEqualTo("unauthorized");
    }

    @Test
    void logoutRevokesTheFamilyIsIdempotentAndNeedsAnAccessToken() {
        JsonNode pair = post(LOGIN, null, "{\"email\":\"emma@aforo.example\",\"password\":\"" + PASSWORD + "\"}").json();
        String access = pair.path("accessToken").asText();
        String body = "{\"refreshToken\":\"" + pair.path("refreshToken").asText() + "\"}";
        assertThat(post("/api/v1/auth/logout", access, body).status()).isEqualTo(204);
        assertThat(post(REFRESH, null, body).code()).isEqualTo("unauthorized");
        assertThat(post("/api/v1/auth/logout", access, body).status()).isEqualTo(204);
        Reply anonymous = post("/api/v1/auth/logout", null, body);
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.header("WWW-Authenticate")).contains("Bearer");
    }

    @Test
    void rejectsMissingMalformedAndForgedTokens() throws Exception {
        assertThat(get("/api/v1/me", null).header("WWW-Authenticate")).contains("Bearer");
        assertThat(get("/api/v1/me", "not-a-jwt").code()).isEqualTo("unauthorized");
        assertThat(get("/api/v1/me", null, "Authorization", "Basic YXZhOnB3").code()).isEqualTo("unauthorized");

        Instant iat = Instant.parse("2027-03-01T12:00:00Z");
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(AVA_ID).issueTime(Date.from(iat))
                .expirationTime(Date.from(iat.plusSeconds(900))).jwtID("00000000-0000-4000-8000-000000000001").build();
        String none = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes())
                + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toString().getBytes()) + ".";
        assertThat(get("/api/v1/me", none).code()).isEqualTo("unauthorized");

        SignedJWT hs = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("aforo-1").build(), claims);
        hs.sign(new MACSigner("0123456789abcdef0123456789abcdef"));
        assertThat(get("/api/v1/me", hs.serialize()).code()).isEqualTo("unauthorized");

        String kid = get("/.well-known/jwks.json", null).json().path("keys").get(0).path("kid").asText();
        ECKey foreign = new ECKeyGenerator(Curve.P_256).keyID(kid).generate();
        SignedJWT forged = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(kid).build(), claims);
        forged.sign(new ECDSASigner(foreign));
        assertThat(get("/api/v1/me", forged.serialize()).code()).isEqualTo("unauthorized");

        SignedJWT embedded = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(kid)
                .jwk(foreign.toPublicJWK()).build(), claims);
        embedded.sign(new ECDSASigner(foreign));
        assertThat(get("/api/v1/me", embedded.serialize()).code()).isEqualTo("unauthorized");

        String genuine = login("liam");
        String[] parts = genuine.split("\\.");
        String swapped = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(claims.toString().getBytes()) + "." + parts[2];
        assertThat(get("/api/v1/me", swapped).code()).isEqualTo("unauthorized");
        assertThat(get("/api/v1/me", genuine).status()).isEqualTo(200);
    }

    @Test
    void loginIsLimitedToTenPerMinutePerIp() {
        Reply first = post(LOGIN, null, "{\"email\":\"ava@aforo.example\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(first.header("RateLimit-Policy")).isEqualTo("\"login\";q=10;w=60");
        assertThat(first.header("RateLimit")).startsWith("\"login\";r=9;t=");
        for (int i = 0; i < 9; i++) {
            assertThat(post(LOGIN, null, "{\"email\":\"ava@aforo.example\",\"password\":\"Wrong-Password-1\"}")
                    .status()).isEqualTo(401);
        }
        Reply limited = post(LOGIN, null, "{\"email\":\"ava@aforo.example\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.code()).isEqualTo("rate-limited");
        assertThat(Integer.parseInt(limited.header("Retry-After"))).isBetween(0, 60);
        assertThat(limited.header("RateLimit")).contains("r=0");
        post("/__test__/reset", null, null);
        assertThat(post(LOGIN, null, "{\"email\":\"ava@aforo.example\",\"password\":\"" + PASSWORD + "\"}")
                .header("RateLimit")).contains("r=9");
    }

    @Test
    void authenticatedRequestsCarryTheUserPolicy() {
        Reply me = get("/api/v1/me", login("emma"));
        assertThat(me.header("RateLimit-Policy")).isEqualTo("\"user\";q=120;w=60");
        assertThat(me.header("RateLimit")).startsWith("\"user\";r=119;");
    }
}
