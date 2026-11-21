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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional outbox (spec §3.6): every webhook-worthy change writes its envelope and one
 * pending delivery per matching subscription in the transaction of the change, so nothing is
 * sent for a rolled-back change and nothing is lost for a committed one. Envelopes are
 * {@code {id, type, occurredAt, orgId, data: {booking|event}}}.
 */
@Component
public class WebhookEvents {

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
        for (WebhookSubscriptionEntity subscription : subscriptions.active(orgId)) {
            if (subscription.subscribes(type)) {
                deliveries.save(new WebhookDeliveryEntity(UUID.randomUUID(), subscription.getId(), orgId, id, type, id,
                        resourceId, payload, clock.now(), real));
            }
        }
    }
}
