package dev.aforo.application.port;

import dev.aforo.application.model.WebhookDeliveryEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of webhook deliveries. */
public interface WebhookDeliveryRepository extends JpaRepository<WebhookDeliveryEntity, UUID> {

    /**
     * @param id        delivery
     * @param webhookId subscription
     * @return the delivery, row-locked
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from WebhookDeliveryEntity d where d.id = :id and d.webhookId = :webhookId")
    Optional<WebhookDeliveryEntity> lockByIdAndWebhookId(@Param("id") UUID id, @Param("webhookId") UUID webhookId);

    /**
     * @param id delivery
     * @return the delivery, row-locked (dispatcher)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from WebhookDeliveryEntity d where d.id = :id")
    Optional<WebhookDeliveryEntity> lockById(@Param("id") UUID id);

    /**
     * @param id        delivery
     * @param webhookId subscription
     * @return true when the delivery belongs to the subscription
     */
    boolean existsByIdAndWebhookId(UUID id, UUID webhookId);

    /**
     * Newest first.
     *
     * @param webhookId subscription
     * @param before    sequence of the previous page's last row ({@code Long.MAX_VALUE} first)
     * @param limit     page size
     * @return deliveries
     */
    @Query("select d from WebhookDeliveryEntity d where d.webhookId = :webhookId and d.seq < :before order by d.seq desc")
    List<WebhookDeliveryEntity> page(@Param("webhookId") UUID webhookId, @Param("before") long before, Limit limit);
}
