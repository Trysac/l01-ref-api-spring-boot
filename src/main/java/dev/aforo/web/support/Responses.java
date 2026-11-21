package dev.aforo.web.support;

import dev.aforo.application.Json;
import dev.aforo.application.view.Views.Tagged;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * JSON responses serialized with the application mapper ({@link Json}); the content type is
 * set explicitly so no content negotiation can turn a success into a 406.
 */
public final class Responses {

    private Responses() {
    }

    /**
     * @param body body
     * @return 200 with JSON
     */
    public static ResponseEntity<byte[]> ok(Object body) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(Json.bytes(body));
    }

    /**
     * @param tagged body and ETag
     * @return 200 with JSON and ETag
     */
    public static ResponseEntity<byte[]> ok(Tagged<?> tagged) {
        return ResponseEntity.ok().eTag(tagged.etag()).contentType(MediaType.APPLICATION_JSON)
                .body(Json.bytes(tagged.body()));
    }

    /**
     * @param location path of the created resource
     * @param body     body
     * @return 201 with JSON and Location
     */
    public static ResponseEntity<byte[]> created(String location, Object body) {
        return ResponseEntity.status(201).header(HttpHeaders.LOCATION, location)
                .contentType(MediaType.APPLICATION_JSON).body(Json.bytes(body));
    }

    /**
     * @param location path of the created resource
     * @param tagged   body and ETag
     * @return 201 with JSON, Location and ETag
     */
    public static ResponseEntity<byte[]> created(String location, Tagged<?> tagged) {
        return ResponseEntity.status(201).header(HttpHeaders.LOCATION, location).eTag(tagged.etag())
                .contentType(MediaType.APPLICATION_JSON).body(Json.bytes(tagged.body()));
    }

    /**
     * A creation whose body shows a secret once (webhook secret, calendar token): never cached
     * (security review F-03).
     *
     * @param location path of the created resource
     * @param tagged   body and ETag, or null ETag
     * @param body     body when there is no ETag
     * @return 201 with JSON, Location and {@code Cache-Control: no-store}
     */
    public static ResponseEntity<byte[]> createdNoStore(String location, Tagged<?> tagged, Object body) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(201).header(HttpHeaders.LOCATION, location)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").contentType(MediaType.APPLICATION_JSON);
        if (tagged != null) {
            return builder.eTag(tagged.etag()).body(Json.bytes(tagged.body()));
        }
        return builder.body(Json.bytes(body));
    }

    /**
     * Token responses carry {@code Cache-Control: no-store} (spec §3.7).
     *
     * @param status 200 or 201
     * @param body   body
     * @return the response
     */
    public static ResponseEntity<byte[]> tokens(int status, Object body) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.APPLICATION_JSON).body(Json.bytes(body));
    }

    /**
     * @param body body
     * @return 202 with JSON
     */
    public static ResponseEntity<byte[]> accepted(Object body) {
        return ResponseEntity.accepted().contentType(MediaType.APPLICATION_JSON).body(Json.bytes(body));
    }

    /**
     * @param location {@code Location}
     * @param body     body
     * @return {@code 202} with {@code Location} and no ETag
     */
    public static ResponseEntity<byte[]> accepted(String location, Object body) {
        return ResponseEntity.accepted().header(HttpHeaders.LOCATION, location)
                .contentType(MediaType.APPLICATION_JSON).body(Json.bytes(body));
    }

    /** @return 204 */
    public static ResponseEntity<byte[]> noContent() {
        return ResponseEntity.noContent().build();
    }
}
