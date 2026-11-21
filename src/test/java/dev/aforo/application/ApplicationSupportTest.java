package dev.aforo.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Cursors, preconditions, JSON patch diff, wire helpers and payload parsing. */
class ApplicationSupportTest {

    private final Cursors cursors = new Cursors(new byte[32]);

    @Test
    void cursorsRoundTripAndRejectTamperingAndForeignScopes() {
        String cursor = cursors.encode("members:x", 42L);
        assertThat(cursors.parse("4", cursor, "members:x").after()).containsExactly("42");
        assertThat(cursors.parse(null, null, "s").limit()).isEqualTo(20);
        for (String bad : List.of("AAAA" + cursor, cursor + "x", "not-a-cursor", "a.b", "")) {
            assertThatThrownBy(() -> cursors.parse(null, bad, "members:x"))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.problem()).isEqualTo(ProblemCode.INVALID_CURSOR));
        }
        assertThatThrownBy(() -> cursors.parse(null, cursor, "venues:x")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> new Cursors(new byte[8])).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void limitMustBeBetweenOneAndOneHundred() {
        assertThat(cursors.parse("100", null, "s").limit()).isEqualTo(100);
        for (String bad : List.of("0", "101", "ten", "-1")) {
            assertThatThrownBy(() -> cursors.parse(bad, null, "s"))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.problem()).isEqualTo(ProblemCode.MALFORMED_REQUEST));
        }
    }

    @Test
    void pageBuildsANextCursorOnlyWhenThereIsMore() {
        Cursors.Page<Integer> last = cursors.page(List.of(1, 2), 2, i -> new Object[] {i}, "s");
        assertThat(last.nextCursor()).isNull();
        Cursors.Page<Integer> more = cursors.page(List.of(1, 2, 3), 2, i -> new Object[] {i}, "s");
        assertThat(more.data()).containsExactly(1, 2);
        assertThat(cursors.parse(null, more.nextCursor(), "s").after()).containsExactly("2");
    }

    @Test
    void ifMatchIsRequiredAndCompared() {
        assertThatThrownBy(() -> Preconditions.requireIfMatch(null, "\"a\""))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.problem()).isEqualTo(ProblemCode.PRECONDITION_REQUIRED));
        assertThatThrownBy(() -> Preconditions.requireIfMatch("\"b\"", "\"a\""))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.problem()).isEqualTo(ProblemCode.PRECONDITION_FAILED));
        assertThatThrownBy(() -> Preconditions.requireIfMatch("W/\"a\"", "\"a\"")).isInstanceOf(ApiException.class);
        Preconditions.requireIfMatch("\"b\", \"a\"", "\"a\"");
        Preconditions.requireIfMatch("*", "\"a\"");
        assertThat(Preconditions.notModified("W/\"a\"", "\"a\"")).isTrue();
        assertThat(Preconditions.notModified(null, "\"a\"")).isFalse();
        assertThatThrownBy(() -> Preconditions.checkHeaderShape("If-Match", "x".repeat(129)))
                .isInstanceOf(ApiException.class);
        Preconditions.checkHeaderShape("If-Match", null);
    }

    @Test
    void diffProducesRfc6902Operations() {
        JsonNode before = Json.tree(java.util.Map.of("a", 1, "b", "x", "c/d", 2));
        JsonNode after = Json.tree(java.util.Map.of("a", 2, "b", "x", "e", true));
        String patch = Json.diff(before, after).toString();
        assertThat(patch).contains("{\"op\":\"replace\",\"path\":\"/a\",\"value\":2}");
        assertThat(patch).contains("{\"op\":\"remove\",\"path\":\"/c~1d\"}");
        assertThat(patch).contains("{\"op\":\"add\",\"path\":\"/e\",\"value\":true}");
        assertThat(Json.diff(null, after).get(0).path("path").asText()).isEmpty();
        assertThat(Json.diff(before, null).get(0).path("op").asText()).isEqualTo("remove");
        assertThat(Json.diff(before, before)).isEmpty();
    }

    @Test
    void wireHelpers() {
        UUID id = UUID.fromString("9cf1602c-0b2c-5d8e-850c-e56e465f0a54");
        assertThat(Wire.etag(id, 1)).matches("^\"[0-9a-f]{16}\"$").isNotEqualTo(Wire.etag(id, 2));
        assertThat(Wire.parseUuid(id.toString())).contains(id);
        assertThat(Wire.parseUuid("9cf1602c0b2c5d8e850ce56e465f0a54")).isEmpty();
        assertThat(Wire.parseTime("2027-03-01T12:00:00+01:00")).map(Wire::time).contains("2027-03-01T11:00:00Z");
        assertThat(Wire.parseTime("yesterday")).isEmpty();
    }

    @Test
    void payloadDistinguishesMalformedFromInvalid() {
        assertThatThrownBy(() -> Payload.of("{\"a\":".getBytes(), (s, b) -> List.of()).parse())
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.problem()).isEqualTo(ProblemCode.MALFORMED_REQUEST));
        assertThatThrownBy(() -> Payload.of(new byte[0], (s, b) -> List.of()).parse()).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Payload.of("{\"a\":1,\"a\":2}".getBytes(), (s, b) -> List.of()).parse())
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Payload.of("{}".getBytes(), (s, b) -> List.of(new FieldError("/a", "x", "y")))
                .read("X"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.problem()).isEqualTo(ProblemCode.VALIDATION_FAILED));
    }
}
