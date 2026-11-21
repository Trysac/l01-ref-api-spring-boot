package dev.aforo.application.port;

import dev.aforo.application.model.InvitationEntity;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port of invitations (RN-15). */
public interface InvitationRepository extends JpaRepository<InvitationEntity, UUID> {

    /**
     * @param orgId organization
     * @param email lower-case email
     * @param now   business clock
     * @param limit at most this many rows
     * @return the pending, unexpired invitations of (org, email), newest first (at most one in practice)
     */
    @Query("select i from InvitationEntity i where i.orgId = :orgId and i.email = :email"
            + " and i.status = dev.aforo.domain.InvitationStatus.PENDING and i.expiresAt > :now order by i.seq desc")
    List<InvitationEntity> findPending(@Param("orgId") UUID orgId, @Param("email") String email,
                                       @Param("now") Instant now, Limit limit);

    /**
     * @param id    invitation id
     * @param orgId organization
     * @return the invitation of that organization, row-locked (concurrent revokes audit once)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InvitationEntity i where i.id = :id and i.orgId = :orgId")
    Optional<InvitationEntity> lockByIdAndOrgId(@Param("id") UUID id, @Param("orgId") UUID orgId);

    /**
     * @param id invitation id
     * @return the invitation, row-locked (concurrent accepts create one membership)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InvitationEntity i where i.id = :id")
    Optional<InvitationEntity> lockById(@Param("id") UUID id);

    /**
     * The caller's pending, unexpired invitations, newest first, keyset on {@code seq}.
     *
     * @param email  the caller's lower-case email
     * @param before exclusive upper bound of {@code seq}
     * @param now    business clock
     * @param limit  page size + 1
     * @return the rows
     */
    @Query("select i from InvitationEntity i where i.email = :email and i.seq < :before"
            + " and i.status = dev.aforo.domain.InvitationStatus.PENDING and i.expiresAt > :now order by i.seq desc")
    List<InvitationEntity> mine(@Param("email") String email, @Param("before") long before,
                                @Param("now") Instant now, Limit limit);
}
