package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.ReactivationChallenge;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReactivationChallengeRepository extends JpaRepository<ReactivationChallenge, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ReactivationChallenge c WHERE c.tenantId = :tenantId AND c.userId = :userId AND c.tokenHash = :tokenHash")
    Optional<ReactivationChallenge> findByTenantUserAndHashForUpdate(
            @Param("tenantId") UUID tenantId,
            @Param("userId") UUID userId,
            @Param("tokenHash") String tokenHash
    );

    List<ReactivationChallenge> findByTenantIdAndUserIdAndStatus(UUID tenantId, UUID userId, String status);

    @Modifying
    @Query("UPDATE ReactivationChallenge c SET c.status = 'USED', c.usedAt = :now WHERE c.id = :id AND c.status = 'PENDING' AND c.expiresAt > :now AND c.attemptCount < 5")
    int consumeIfPendingAndValid(@Param("id") UUID id, @Param("now") Instant now);
}
