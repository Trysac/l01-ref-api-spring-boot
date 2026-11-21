package dev.aforo.application;

import dev.aforo.application.model.OutboxEntity;
import dev.aforo.application.model.WebhookDeliveryEntity;
import dev.aforo.application.model.WebhookSubscriptionEntity;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.OutboxRepository;
import dev.aforo.application.port.WebhookDeliveryRepository;
import dev.aforo.application.port.WebhookSubscriptionRepository;
import dev.aforo.application.view.Views;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Transactional outbox (spec §3.6): every webhook-worthy change writes its envelope and one
 * pending delivery per matching subscription in the transaction of the change, so nothing is
 * sent for a rolled-back change and nothing is lost for a committed one. Envelopes are
 * {@code {id, type, occurredAt, orgId, data: {booking|event}}}.
 */
@Component
public class WebhookEvents {

    private static final Object CACHE_KEY = new Object();

    private final OutboxRepository outbox;
    private final WebhookSubscriptionRepository subscriptions;
    private final WebhookDeliveryRepository deliveries;
    private final BusinessClock clock;

    WebhookEvents(OutboxRepository outbox, WebhookSubscriptionRepository subscriptions,
                  WebhookDeliveryRepository deliveries, BusinessClock clock) {
        this.outbox = outbox;
        this.subscriptions = subscriptions;
        this.deliveries = deliveries;
        this.clock = clock;
    }

    /**
     * {@code booking.*} notification.
     *
     * @param type    booking.confirmed, waitlisted, promoted, cancelled or checked_in
     * @param booking wire representation after the change
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void booking(String type, Views.Booking booking) {
        emit(booking.orgId(), type, "booking", booking.id(), Map.of("booking", booking));
    }

    /**
     * {@code event.*} notification.
     *
     * @param type  event.updated or event.cancelled
     * @param event wire representation after the change
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void event(String type, Views.Event event) {
        emit(event.orgId(), type, "event", event.id(), Map.of("event", event));
    }

    private void emit(UUID orgId, String type, String resourceType, UUID resourceId, Map<String, Object> data) {
        UUID id = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("id", id);
        envelope.put("type", type);
        envelope.put("occurredAt", Wire.time(clock.now()));
        envelope.put("orgId", orgId);
        envelope.put("data", data);
        String payload = Json.text(envelope);
        Instant real = Instant.now();
        outbox.save(new OutboxEntity(id, orgId, type, resourceType, resourceId, payload, clock.now(), real));
        String traceId = MDC.get("traceId");
        for (WebhookSubscriptionEntity subscription : activeSubscriptions(orgId)) {
            if (subscription.subscribes(type)) {
                deliveries.save(new WebhookDeliveryEntity(UUID.randomUUID(), subscription.getId(), orgId, id, type, id,
                        resourceId, payload, clock.now(), real, traceId));
            }
        }
    }

    /**
     * Active subscriptions of the organization, loaded once per transaction: a cascade that
     * emits one notification per booking under the event lock must not re-query them.
     */
    @SuppressWarnings("unchecked")
    private List<WebhookSubscriptionEntity> activeSubscriptions(UUID orgId) {
        Map<UUID, List<WebhookSubscriptionEntity>> cache =
                (Map<UUID, List<WebhookSubscriptionEntity>>) TransactionSynchronizationManager.getResource(CACHE_KEY);
        if (cache == null) {
            Map<UUID, List<WebhookSubscriptionEntity>> fresh = new HashMap<>();
            TransactionSynchronizationManager.bindResource(CACHE_KEY, fresh);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(CACHE_KEY);
                }
            });
            cache = fresh;
        }
        return cache.computeIfAbsent(orgId, subscriptions::active);
    }
}
