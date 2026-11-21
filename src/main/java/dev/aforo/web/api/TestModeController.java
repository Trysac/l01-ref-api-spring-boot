package dev.aforo.web.api;

import dev.aforo.application.Payload;
import dev.aforo.application.TestUsersService;
import dev.aforo.application.port.SchemaValidator;
import dev.aforo.application.port.TestModeOperations;
import dev.aforo.web.support.Responses;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-mode endpoints (spec §3.9). Without test mode the routing filter answers {@code 404}
 * before these handlers are reached.
 */
@RestController
public class TestModeController {

    private final TestModeOperations operations;
    private final TestUsersService testUsers;
    private final SchemaValidator schemas;

    TestModeController(TestModeOperations operations, TestUsersService testUsers, SchemaValidator schemas) {
        this.operations = operations;
        this.testUsers = testUsers;
        this.schemas = schemas;
    }

    @PostMapping("/__test__/reset")
    ResponseEntity<byte[]> reset() {
        operations.reset();
        return Responses.noContent();
    }

    @GetMapping("/__test__/fingerprint")
    ResponseEntity<byte[]> fingerprint() {
        return Responses.ok(operations.fingerprint());
    }

    @PostMapping("/__test__/users")
    ResponseEntity<byte[]> users(@RequestBody(required = false) byte[] body) {
        return Responses.tokens(201, testUsers.create(Payload.of(body, schemas)));
    }
}
