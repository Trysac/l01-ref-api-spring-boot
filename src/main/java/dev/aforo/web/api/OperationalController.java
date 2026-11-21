package dev.aforo.web.api;

import dev.aforo.application.Json;
import dev.aforo.infrastructure.contract.ContractDocument;
import dev.aforo.infrastructure.security.JwtAccessTokens;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints outside {@code /api} (spec §3.7): health, readiness, metrics, JWKS and the contract. */
@RestController
public class OperationalController {

    private final ContractDocument contract;
    private final JwtAccessTokens tokens;
    private final PrometheusMeterRegistry prometheus;
    private final DataSource dataSource;
    private final ApplicationAvailability availability;

    OperationalController(ContractDocument contract, JwtAccessTokens tokens, PrometheusMeterRegistry prometheus,
                          DataSource dataSource, ApplicationAvailability availability) {
        this.contract = contract;
        this.tokens = tokens;
        this.prometheus = prometheus;
        this.dataSource = dataSource;
        this.availability = availability;
    }

    @GetMapping("/healthz")
    ResponseEntity<byte[]> healthz() {
        return json(200, Map.of("status", "ok"));
    }

    @GetMapping("/readyz")
    ResponseEntity<byte[]> readyz() {
        boolean accepting = availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC;
        boolean database;
        try (var connection = dataSource.getConnection()) {
            database = connection.isValid(2);
        } catch (java.sql.SQLException e) {
            database = false;
        }
        boolean ready = accepting && database;
        return json(ready ? 200 : 503, Map.of("status", ready ? "ok" : "down",
                "checks", Map.of("database", database ? "ok" : "down", "startup", accepting ? "ok" : "pending")));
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
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(contract.json());
    }

    private static ResponseEntity<byte[]> json(int status, Object body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Json.bytes(body));
    }
}
