package dev.aforo.application.port;

import dev.aforo.application.model.EventEntity;

/**
 * Extension point for the booking side of event changes (part B): RN-06 promotion when the
 * capacity is raised, RN-10 cascade when an event is cancelled, and {@code event.*} webhooks.
 * Every method runs inside the transaction that holds the event row lock.
 */
public interface EventHooks {

    /**
     * Called after an event PATCH was applied (version already bumped).
     *
     * @param event           the updated event
     * @param previousCapacity capacity before the change
     * @param traceId         trace id of the request (audit of promotions)
     */
    void afterUpdate(EventEntity event, int previousCapacity, String traceId);

    /**
     * Called after an event moved to {@code cancelled}, before {@code event.cancel} is audited.
     *
     * @param event   the cancelled event
     * @param actorId the owner who cancelled it
     * @param traceId trace id of the request
     */
    void afterCancel(EventEntity event, java.util.UUID actorId, String traceId);
}
