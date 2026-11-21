package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Venues: role matrix, IANA zones, ETag and If-Match (RN-09 discipline). */
class VenueApiTest extends ApiTestSupport {

    @Test
    void anyMemberListsAndReadsVenues() {
        String liam = login("liam");
        assertThat(get(org(NORTHWIND) + "/venues", liam).json().path("data")).hasSize(2);
        Reply venue = get(org(NORTHWIND) + "/venues/" + VENUE_HALL, liam);
        assertThat(venue.json().path("timezone").asText()).isEqualTo("America/Toronto");
        assertThat(venue.header("ETag")).matches("^\"[^\"]+\"$");
        assertThat(post(org(NORTHWIND) + "/venues", liam, "{\"name\":\"Garage\",\"timezone\":\"UTC\"}").code())
                .isEqualTo("forbidden");
        assertThat(get(org(NORTHWIND) + "/venues/" + "00000000-0000-4000-8000-000000000000", liam).code())
                .isEqualTo("not-found");
    }

    @Test
    void ownerCreatesVenuesWithValidZonesOnly() {
        String ava = login("ava");
        Reply created = post(org(NORTHWIND) + "/venues", ava, "{\"name\":\"Annex\",\"timezone\":\"America/Toronto\"}");
        assertThat(created.status()).isEqualTo(201);
        String id = created.json().path("id").asText();
        assertThat(created.header("Location")).isEqualTo(org(NORTHWIND) + "/venues/" + id);
        assertThat(created.json().path("version").asInt()).isEqualTo(1);
        assertThat(created.json().path("address").isNull()).isTrue();
        assertThat(get(org(NORTHWIND) + "/venues/" + id, ava).header("ETag")).isEqualTo(created.header("ETag"));
        assertThat(post(org(NORTHWIND) + "/venues", ava, "{\"name\":\"N\",\"timezone\":\"Not a zone\"}").code())
                .isEqualTo("validation-failed");
        assertThat(post(org(NORTHWIND) + "/venues", ava, "{\"name\":\"N\",\"timezone\":\"Mars/Olympus_Mons\"}").code())
                .isEqualTo("validation-failed");
    }

    @Test
    void patchNeedsTheCurrentEtagAndBumpsTheVersion() {
        String ava = login("ava");
        String path = org(NORTHWIND) + "/venues/" + VENUE_HALL;
        String etag = get(path, ava).header("ETag");
        assertThat(patch(path, ava, "{\"name\":\"Main Hall\"}").code()).isEqualTo("precondition-required");
        assertThat(patch(path, ava, "{\"name\":\"Main Hall\"}", "If-Match", "\"0000000000000000\"").code())
                .isEqualTo("precondition-failed");
        assertThat(patch(path, ava, "{}", "If-Match", etag).code()).isEqualTo("validation-failed");
        Reply updated = patch(path, ava, "{\"name\":\"Main Hall\",\"address\":null}", "If-Match", etag);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.json().path("version").asInt()).isEqualTo(2);
        assertThat(updated.json().path("address").isNull()).isTrue();
        assertThat(updated.header("ETag")).isNotEqualTo(etag);
        assertThat(get(path, ava).header("ETag")).isEqualTo(updated.header("ETag"));
    }
}
