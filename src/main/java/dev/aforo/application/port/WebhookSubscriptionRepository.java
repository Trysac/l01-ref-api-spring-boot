package dev.aforo.application.port;

import dev.aforo.application.model.WebhookSubscriptionEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of webhook subscriptions. */
public interface WebhookSubscriptionRepository extends JpaRepository<WebhookSubscriptionEntity, UUID> {

    /**
     * @param id    subscription
     * @param orgId organization
     * @return the subscription of that organization
     */
    Optional<WebhookSubscriptionEntity> findByIdAndOrgId(UUID id, UUID orgId);

    /**
     * @param id    subscription
     * @param orgId organization
     * @return the subscription, row-locked
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WebhookSubscriptionEntity w where w.id = :id and w.orgId = :orgId")
    Optional<WebhookSubscriptionEntity> lockByIdAndOrgId(@Param("id") UUID id, @Param("orgId") UUID orgId);

    /**
     * @param orgId organization
     * @return active subscriptions by creation order (fan-out)
     */
    @Query("select w from WebhookSubscriptionEntity w where w.orgId = :orgId and w.active = true order by w.seq")
    List<WebhookSubscriptionEntity> active(@Param("orgId") UUID orgId);

    /**
     * @param orgId organization
     * @param after sequence of the previous page's last row
     * @param limit page size
     * @return subscriptions by creation order
     */
    @Query("select w from WebhookSubscriptionEntity w where w.orgId = :orgId and w.seq > :after order by w.seq")
    List<WebhookSubscriptionEntity> page(@Param("orgId") UUID orgId, @Param("after") long after, Limit limit);
}
