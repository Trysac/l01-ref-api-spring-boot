package dev.aforo.web.api;

import dev.aforo.application.Payload;
import dev.aforo.application.WebhookService;
import dev.aforo.application.port.SchemaValidator;
import dev.aforo.application.view.Views;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Webhook subscriptions and their delivery log. */
@RestController
public class WebhookController {

    private static final String HOOKS = "/api/v1/orgs/{orgId}/webhooks";

    private final WebhookService webhooks;
    private final SchemaValidator schemas;

    WebhookController(WebhookService webhooks, SchemaValidator schemas) {
        this.webhooks = webhooks;
        this.schemas = schemas;
    }

    @GetMapping(HOOKS)
    ResponseEntity<byte[]> list(HttpServletRequest request, @PathVariable String orgId,
                                @RequestParam(required = false) String limit,
                                @RequestParam(required = false) String cursor) {
        return Responses.ok(webhooks.list(RequestContext.caller(request), orgId, limit, cursor));
    }

    @PostMapping(HOOKS)
    ResponseEntity<byte[]> create(HttpServletRequest request, @PathVariable String orgId,
                                  @RequestBody(required = false) byte[] body) {
        Views.Tagged<Views.WebhookCreated> created = webhooks.create(RequestContext.caller(request), orgId,
                Payload.of(body, schemas));
        return Responses.createdNoStore("/api/v1/orgs/" + created.body().orgId() + "/webhooks/" + created.body().id(),
                created, null);
    }

    @GetMapping(HOOKS + "/{webhookId}")
    ResponseEntity<byte[]> get(HttpServletRequest request, @PathVariable String orgId, @PathVariable String webhookId) {
        return Responses.ok(webhooks.get(RequestContext.caller(request), orgId, webhookId));
    }

    @DeleteMapping(HOOKS + "/{webhookId}")
    ResponseEntity<byte[]> delete(HttpServletRequest request, @PathVariable String orgId,
                                  @PathVariable String webhookId,
                                  @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        webhooks.delete(RequestContext.caller(request), orgId, webhookId, ifMatch);
        return Responses.noContent();
    }

    @GetMapping(HOOKS + "/{webhookId}/deliveries")
    ResponseEntity<byte[]> deliveries(HttpServletRequest request, @PathVariable String orgId,
                                      @PathVariable String webhookId, @RequestParam(required = false) String limit,
                                      @RequestParam(required = false) String cursor) {
        return Responses.ok(webhooks.deliveries(RequestContext.caller(request), orgId, webhookId, limit, cursor));
    }

    @PostMapping(HOOKS + "/{webhookId}/deliveries/{deliveryId}/redeliver")
    ResponseEntity<byte[]> redeliver(HttpServletRequest request, @PathVariable String orgId,
                                     @PathVariable String webhookId, @PathVariable String deliveryId) {
        return Responses.accepted(webhooks.redeliver(RequestContext.caller(request), orgId, webhookId, deliveryId));
    }
}
