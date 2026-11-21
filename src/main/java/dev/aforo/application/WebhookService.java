package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.WebhookDeliveryEntity;
import dev.aforo.application.model.WebhookSubscriptionEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.SecretCipher;
import dev.aforo.application.port.WebhookDeliveryRepository;
import dev.aforo.application.port.WebhookSubscriptionRepository;
import dev.aforo.application.port.WebhookTargetPolicy;
import dev.aforo.application.view.Views;
import dev.aforo.application.view.Views.Tagged;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Webhook subscriptions (owner only): list, create (secret shown once, stored encrypted), get,
 * delete with {@code If-Match}; the delivery log and redelivery of one delivery.
 */
@Service
public class WebhookService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final WebhookSubscriptionRepository subscriptions;
    private final WebhookDeliveryRepository deliveries;
    private final TenantAccess access;
    private final Cursors cursors;
    private final AuditLog audit;
    private final SecretCipher cipher;
    private final WebhookTargetPolicy targets;
    private final BusinessClock clock;

    WebhookService(WebhookSubscriptionRepository subscriptions, WebhookDeliveryRepository deliveries,
                   TenantAccess access, Cursors cursors, AuditLog audit, SecretCipher cipher,
                   WebhookTargetPolicy targets, BusinessClock clock) {
        this.subscriptions = subscriptions;
        this.deliveries = deliveries;
        this.access = access;
        this.cursors = cursors;
        this.audit = audit;
        this.cipher = cipher;
        this.targets = targets;
        this.clock = clock;
    }

    /**
     * @param caller caller
     * @param orgId  raw organization id
     * @param limit  raw limit
     * @param cursor raw cursor
     * @return subscriptions by creation order
     */
    @Transactional(readOnly = true)
    public Page<Views.Webhook> list(Caller caller, String orgId, String limit, String cursor) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        String scope = "webhooks:" + tenant.orgId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        var rows = subscriptions.page(tenant.orgId(), page.afterLong(0), Limit.of(page.limit() + 1));
        Page<WebhookSubscriptionEntity> slice = cursors.page(rows, page.limit(), w -> new Object[] {w.getSeq()}, scope);
        return new Page<>(slice.data().stream().map(Views.Webhook::of).toList(), slice.nextCursor());
    }

    /**
     * @param caller caller
     * @param orgId  raw organization id
     * @param body   request body
     * @return the subscription with its secret, and its ETag
     */
    @Transactional
    public Tagged<Views.WebhookCreated> create(Caller caller, String orgId, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        tenant.requireOwner();
        JsonNode json = body.read("WebhookSubscriptionCreate");
        String url = json.get("url").asText();
        if (!targets.allowed(url)) {
            throw ApiException.invalidField("/url", "Target URL is not allowed (https to a public address only)",
                    "URL de destino no permitida (solo https a una dirección pública)");
        }
        List<String> events = new ArrayList<>();
        json.get("events").forEach(e -> events.add(e.asText()));
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String secret = "whsec_" + HexFormat.of().formatHex(random);
        JsonNode description = json.get("description");
        WebhookSubscriptionEntity hook = subscriptions.save(new WebhookSubscriptionEntity(UUID.randomUUID(),
                tenant.orgId(), url, events, description == null || description.isNull() ? null : description.asText(),
                cipher.encrypt(secret), clock.now()));
        Views.Webhook view = Views.Webhook.of(hook);
        audit.record(tenant.orgId(), caller.userId(), "webhook.create", "webhook", hook.getId(), null, view,
                caller.traceId());
        return new Tagged<>(Views.WebhookCreated.of(view, secret), Wire.etag(hook.getId(), hook.getVersion()));
    }

    /**
     * @param caller    caller
     * @param orgId     raw organization id
     * @param webhookId raw webhook id
     * @return the subscription (never the secret) and its ETag
     */
    @Transactional(readOnly = true)
    public Tagged<Views.Webhook> get(Caller caller, String orgId, String webhookId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        WebhookSubscriptionEntity hook = find(tenant, webhookId);
        tenant.requireOwner();
        return new Tagged<>(Views.Webhook.of(hook), Wire.etag(hook.getId(), hook.getVersion()));
    }

    /**
     * Deletes a subscription; its pending deliveries are dropped (cascade).
     *
     * @param caller    caller
     * @param orgId     raw organization id
     * @param webhookId raw webhook id
     * @param ifMatch   raw If-Match
     */
    @Transactional
    public void delete(Caller caller, String orgId, String webhookId, String ifMatch) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        WebhookSubscriptionEntity hook = subscriptions.lockByIdAndOrgId(TenantAccess.id(webhookId), tenant.orgId())
                .orElseThrow(TenantAccess::notFound);
        tenant.requireOwner();
        Preconditions.checkHeaderShape("If-Match", ifMatch);
        Preconditions.requireIfMatch(ifMatch, Wire.etag(hook.getId(), hook.getVersion()));
        Views.Webhook before = Views.Webhook.of(hook);
        subscriptions.delete(hook);
        audit.record(tenant.orgId(), caller.userId(), "webhook.delete", "webhook", hook.getId(), before, null,
                caller.traceId());
    }

    /**
     * @param caller    caller
     * @param orgId     raw organization id
     * @param webhookId raw webhook id
     * @param limit     raw limit
     * @param cursor    raw cursor
     * @return deliveries, newest first
     */
    @Transactional(readOnly = true)
    public Page<Views.Delivery> deliveries(Caller caller, String orgId, String webhookId, String limit, String cursor) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        WebhookSubscriptionEntity hook = find(tenant, webhookId);
        tenant.requireOwner();
        String scope = "deliveries:" + hook.getId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        var rows = deliveries.page(hook.getId(), page.first() ? Long.MAX_VALUE : page.afterLong(0),
                Limit.of(page.limit() + 1));
        Page<WebhookDeliveryEntity> slice = cursors.page(rows, page.limit(), d -> new Object[] {d.getSeq()}, scope);
        return new Page<>(slice.data().stream().map(Views.Delivery::of).toList(), slice.nextCursor());
    }

    /**
     * Schedules one immediate attempt of the same delivery (spec §3.6); an attempt already in
     * flight does not swallow it.
     *
     * @param caller     caller
     * @param orgId      raw organization id
     * @param webhookId  raw webhook id
     * @param deliveryId raw delivery id
     * @return the delivery
     */
    @Transactional
    public Views.Delivery redeliver(Caller caller, String orgId, String webhookId, String deliveryId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        WebhookSubscriptionEntity hook = find(tenant, webhookId);
        WebhookDeliveryEntity delivery = deliveries.lockByIdAndWebhookId(TenantAccess.id(deliveryId), hook.getId())
                .orElseThrow(TenantAccess::notFound);
        tenant.requireOwner();
        delivery.requestRedelivery(Instant.now(), clock.now());
        return Views.Delivery.of(delivery);
    }

    private WebhookSubscriptionEntity find(TenantAccess.Tenant tenant, String webhookId) {
        return subscriptions.findByIdAndOrgId(TenantAccess.id(webhookId), tenant.orgId())
                .orElseThrow(TenantAccess::notFound);
    }
}
