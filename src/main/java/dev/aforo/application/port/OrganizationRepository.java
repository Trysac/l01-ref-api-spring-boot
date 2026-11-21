package dev.aforo.application.port;

import dev.aforo.application.model.OrganizationEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of organizations. */
public interface OrganizationRepository extends JpaRepository<OrganizationEntity, UUID> {

    /**
     * @param slug slug
     * @return true when taken
     */
    boolean existsBySlug(String slug);

    /**
     * Row lock on the organization: the mutex of membership changes (last-owner rule).
     *
     * @param id organization
     * @return the locked organization
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrganizationEntity o where o.id = :id")
    Optional<OrganizationEntity> lockById(@Param("id") UUID id);

    /**
     * Organizations where the user is a member, by organization creation order.
     *
     * @param userId user
     * @param after  sequence of the last row of the previous page (0 for the first page)
     * @param limit  page size
     * @return the page
     */
    @Query("""
            select o from OrganizationEntity o
            where o.seq > :after and exists (
                select 1 from MembershipEntity m where m.orgId = o.id and m.userId = :userId)
            order by o.seq""")
    List<OrganizationEntity> pageForUser(@Param("userId") UUID userId, @Param("after") long after, Limit limit);
}
