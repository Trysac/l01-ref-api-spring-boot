package dev.aforo.application.port;

import dev.aforo.application.model.UserEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of users. */
public interface UserRepository extends JpaRepository<UserEntity, UUID> {

    /**
     * @param emailNormalized lower-case email
     * @return the user
     */
    Optional<UserEntity> findByEmailNormalized(String emailNormalized);

    /**
     * @param emailNormalized lower-case email
     * @return true when taken
     */
    boolean existsByEmailNormalized(String emailNormalized);

    /**
     * @param emails lower-case emails
     * @return the users that exist among them
     */
    List<UserEntity> findByEmailNormalizedIn(Collection<String> emails);
}
