package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.model.MembershipEntity;
import dev.aforo.application.model.UserEntity;
import dev.aforo.application.port.AccessTokens;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.MembershipRepository;
import dev.aforo.application.port.OrganizationRepository;
import dev.aforo.application.port.TestModeOperations;
import dev.aforo.application.port.UserRepository;
import dev.aforo.application.view.Views;
import dev.aforo.domain.Role;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code POST /__test__/users} (spec §3.9, ADR-0007 of the spec): bulk members with ready access
 * tokens for the race layer. Users share the seed password hash, computed once. Not audited.
 */
@Service
public class TestUsersService {

    private final UserRepository users;
    private final MembershipRepository memberships;
    private final OrganizationRepository orgs;
    private final TestModeOperations testMode;
    private final AccessTokens accessTokens;
    private final BusinessClock clock;

    TestUsersService(UserRepository users, MembershipRepository memberships, OrganizationRepository orgs,
                     TestModeOperations testMode, AccessTokens accessTokens, BusinessClock clock) {
        this.users = users;
        this.memberships = memberships;
        this.orgs = orgs;
        this.testMode = testMode;
        this.accessTokens = accessTokens;
        this.clock = clock;
    }

    /**
     * Creates {@code <emailPrefix>-NNN@aforo.example} users and their memberships.
     *
     * @param body request body
     * @return the users with access tokens
     */
    @Transactional
    public Views.TestUsers create(Payload body) {
        JsonNode json = body.read("TestUsersRequest");
        UUID orgId = UUID.fromString(json.get("orgId").asText());
        if (!orgs.existsById(orgId)) {
            throw TenantAccess.notFound();
        }
        Role role = json.hasNonNull("role") ? Role.fromWire(json.get("role").asText()).orElseThrow() : Role.MEMBER;
        int count = json.get("count").asInt();
        String prefix = json.get("emailPrefix").asText();
        List<String> emails = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            emails.add("%s-%03d@aforo.example".formatted(prefix, i));
        }
        if (!users.findByEmailNormalizedIn(emails).isEmpty()) {
            throw ApiException.of(ProblemCode.EMAIL_TAKEN);
        }
        String hash = testMode.seedPasswordHash();
        Instant now = clock.now();
        List<UserEntity> created = new ArrayList<>(count);
        List<MembershipEntity> links = new ArrayList<>(count);
        for (String email : emails) {
            String name = email.substring(0, email.indexOf('@'));
            UserEntity user = new UserEntity(UUID.randomUUID(), email, name, "en", hash, now);
            created.add(user);
            links.add(new MembershipEntity(UUID.randomUUID(), orgId, user.getId(), role, now));
        }
        users.saveAll(created);
        users.flush();
        memberships.saveAll(links);
        return new Views.TestUsers(created.stream()
                .map(u -> new Views.TestUser(u.getId(), u.getEmail(), accessTokens.issue(u.getId())))
                .toList());
    }
}
