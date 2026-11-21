package dev.aforo.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** CSV escaping, iCal text, calendar tokens and canonical JSON. */
class BookingSupportTest {

    @Test
    void csvCellsAreDefusedAndQuoted() {
        assertThat(AttendeeCsv.cell("Ava")).isEqualTo("Ava");
        assertThat(AttendeeCsv.cell("=1+1")).isEqualTo("'=1+1");
        assertThat(AttendeeCsv.cell("+SUM(1)")).isEqualTo("'+SUM(1)");
        assertThat(AttendeeCsv.cell("-2")).isEqualTo("'-2");
        assertThat(AttendeeCsv.cell("@cmd")).isEqualTo("'@cmd");
        assertThat(AttendeeCsv.cell("\tTab")).isEqualTo("'\tTab");
        assertThat(AttendeeCsv.cell("\rCR")).isEqualTo("\"'\rCR\"");
        assertThat(AttendeeCsv.cell("a,b")).isEqualTo("\"a,b\"");
        assertThat(AttendeeCsv.cell("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(AttendeeCsv.cell("")).isEmpty();
    }

    @Test
    void icalTextIsEscapedAndFolded() {
        assertThat(CalendarService.escape("a,b;c\\d\ne")).isEqualTo("a\\,b\\;c\\\\d\\ne");
        StringBuilder out = new StringBuilder();
        CalendarService.line(out, "SUMMARY:" + "ñ".repeat(60));
        for (String line : out.toString().split("\r\n")) {
            assertThat(line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75);
        }
        assertThat(out.toString().replace("\r\n ", "")).isEqualTo("SUMMARY:" + "ñ".repeat(60) + "\r\n");
    }

    @Test
    void calendarTokensAreBoundToTheirOrganization() {
        CalendarTokens tokens = new CalendarTokens(new byte[32]);
        UUID id = UUID.randomUUID();
        UUID org = UUID.randomUUID();
        String token = tokens.issue(id, org);
        assertThat(tokens.verify(token, org)).contains(id);
        assertThat(tokens.verify(token, UUID.randomUUID())).isEmpty();
        assertThat(tokens.verify(token + "x", org)).isEmpty();
        assertThat(tokens.verify("AAAA" + token, org)).isEmpty();
        assertThat(tokens.verify("no-dot", org)).isEmpty();
        assertThat(tokens.verify(null, org)).isEmpty();
        assertThatThrownBy(() -> new CalendarTokens(new byte[4])).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void canonicalJsonIgnoresWhitespaceAndMemberOrder() {
        assertThat(Json.canonical(Json.parse("{ \"b\" : [1, 2.0], \"a\": {\"y\": null, \"x\": \"s\"} }")))
                .isEqualTo("{\"a\":{\"x\":\"s\",\"y\":null},\"b\":[1,2]}");
        assertThat(Json.canonical(Json.parse("{\"seats\":2}"))).isEqualTo(Json.canonical(Json.parse("{ \"seats\" : 2 }")));
    }
}
