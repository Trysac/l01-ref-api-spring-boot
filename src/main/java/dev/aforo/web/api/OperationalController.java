package dev.aforo.web.api;

import dev.aforo.application.Json;
import dev.aforo.application.port.AccessTokens;
import dev.aforo.application.port.ApiContract;
import dev.aforo.application.port.SystemInfo;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints outside {@code /api} (spec §3.7): health, readiness, metrics, JWKS and the contract. */
@RestController
public class OperationalController {

    private final ApiContract contract;
    private final AccessTokens tokens;
    private final PrometheusMeterRegistry prometheus;
    private final SystemInfo system;
    private final ApplicationAvailability availability;

    OperationalController(ApiContract contract, AccessTokens tokens, PrometheusMeterRegistry prometheus,
                          SystemInfo system, ApplicationAvailability availability) {
        this.contract = contract;
        this.tokens = tokens;
        this.prometheus = prometheus;
        this.system = system;
        this.availability = availability;
    }

    @GetMapping("/healthz")
    ResponseEntity<byte[]> healthz() {
        return json(200, Map.of("status", "ok"));
    }

    /**
     * Ready when startup finished, the database answers and every Flyway migration is applied.
     * {@code checks} also carries the build version and the schema version (sheet §3, u605).
     */
    @GetMapping("/readyz")
    ResponseEntity<byte[]> readyz() {
        boolean accepting = availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC;
        boolean database = system.databaseUp();
        boolean migrated = database && system.migrationsApplied();
        boolean ready = accepting && database && migrated;
        Map<String, String> checks = new LinkedHashMap<>();
        checks.put("database", database ? "ok" : "down");
        checks.put("migrations", migrated ? "ok" : "pending");
        checks.put("startup", accepting ? "ok" : "pending");
        checks.put("version", system.version());
        checks.put("schemaVersion", database ? system.schemaVersion() : "unknown");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", ready ? "ok" : "down");
        body.put("checks", checks);
        return json(ready ? 200 : 503, body);
    }

    @GetMapping("/metrics")
    ResponseEntity<String> metrics() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/plain; version=0.0.4; charset=utf-8"))
                .body(prometheus.scrape());
    }

    @GetMapping("/.well-known/jwks.json")
    ResponseEntity<byte[]> jwks() {
        return json(200, tokens.jwks());
    }

    @GetMapping("/openapi.json")
    ResponseEntity<byte[]> openapi() {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(contract.openApiJson());
    }

    private static ResponseEntity<byte[]> json(int status, Object body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Json.bytes(body));
    }
}
