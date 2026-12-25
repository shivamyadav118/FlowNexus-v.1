package com.flownexus.modules.platform.infrastructure;

import com.flownexus.modules.platform.domain.OrganizationActivationToken;
import com.flownexus.modules.platform.domain.OrganizationActivationTokenStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationActivationTokenRepository extends JpaRepository<OrganizationActivationToken, UUID> {

    Optional<OrganizationActivationToken> findByTokenHash(String tokenHash);

    List<OrganizationActivationToken> findAllByOrganizationIdAndStatus(
            UUID organizationId,
            OrganizationActivationTokenStatus status
    );

    Optional<OrganizationActivationToken> findTopByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    Optional<OrganizationActivationToken> findByOrganizationIdAndStatusAndExpiresAtAfter(
            UUID organizationId,
            OrganizationActivationTokenStatus status,
            Instant now
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OrganizationActivationToken t
            SET t.status = com.flownexus.modules.platform.domain.OrganizationActivationTokenStatus.USED,
                t.usedAt = :now
            WHERE t.tokenHash = :tokenHash
              AND t.status = com.flownexus.modules.platform.domain.OrganizationActivationTokenStatus.PENDING
              AND t.expiresAt > :now
            """)
    int consumeIfPendingAndValid(@Param("tokenHash") String tokenHash, @Param("now") Instant now);
}
