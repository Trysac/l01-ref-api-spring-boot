package dev.aforo.web.api;

import dev.aforo.application.AuthService;
import dev.aforo.application.Payload;
import dev.aforo.application.port.SchemaValidator;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code /api/v1/auth/*} and {@code /api/v1/me}. Bodies arrive raw and are validated by the use case. */
@RestController
public class AuthController {

    private final AuthService auth;
    private final SchemaValidator schemas;

    AuthController(AuthService auth, SchemaValidator schemas) {
        this.auth = auth;
        this.schemas = schemas;
    }

    @PostMapping("/api/v1/auth/register")
    ResponseEntity<byte[]> register(@RequestBody(required = false) byte[] body) {
        return Responses.tokens(201, auth.register(Payload.of(body, schemas)));
    }

    @PostMapping("/api/v1/auth/login")
    ResponseEntity<byte[]> login(@RequestBody(required = false) byte[] body) {
        return Responses.tokens(200, auth.login(Payload.of(body, schemas)));
    }

    @PostMapping("/api/v1/auth/refresh")
    ResponseEntity<byte[]> refresh(@RequestBody(required = false) byte[] body) {
        return Responses.tokens(200, auth.refresh(Payload.of(body, schemas)));
    }

    @PostMapping("/api/v1/auth/logout")
    ResponseEntity<byte[]> logout(HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        auth.logout(RequestContext.caller(request), Payload.of(body, schemas));
        return Responses.noContent();
    }

    @GetMapping("/api/v1/me")
    ResponseEntity<byte[]> me(HttpServletRequest request) {
        return Responses.ok(auth.me(RequestContext.caller(request)));
    }
}
