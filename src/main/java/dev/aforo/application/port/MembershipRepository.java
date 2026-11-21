package dev.aforo.application.port;

import dev.aforo.application.model.MembershipEntity;
import dev.aforo.domain.Role;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of memberships. */
public interface MembershipRepository extends JpaRepository<MembershipEntity, UUID> {

    /**
     * @param orgId  organization
     * @param userId user
     * @return the membership
     */
    Optional<MembershipEntity> findByOrgIdAndUserId(UUID orgId, UUID userId);

    /**
     * @param orgId  organization
     * @param userId user
     * @return true when the user is a member
     */
    boolean existsByOrgIdAndUserId(UUID orgId, UUID userId);

    /**
     * Role lookup that does not load the entity (keeps the persistence context clean).
     *
     * @param orgId  organization
     * @param userId user
     * @return the role
     */
    @Query("select m.role from MembershipEntity m where m.orgId = :orgId and m.userId = :userId")
    Optional<Role> findRole(@Param("orgId") UUID orgId, @Param("userId") UUID userId);

    /**
     * @param orgId organization
     * @param role  role
     * @return number of memberships with that role
     */
    long countByOrgIdAndRole(UUID orgId, Role role);

    /**
     * @param userId user
     * @return memberships of the user by creation order
     */
    List<MembershipEntity> findByUserIdOrderBySeqAsc(UUID userId);

    /**
     * A page of members by membership creation order.
     *
     * @param orgId organization
     * @param after sequence of the last row of the previous page
     * @param limit page size
     * @return the page
     */
    @Query("select m from MembershipEntity m where m.orgId = :orgId and m.seq > :after order by m.seq")
    List<MembershipEntity> page(@Param("orgId") UUID orgId, @Param("after") long after, Limit limit);
}
