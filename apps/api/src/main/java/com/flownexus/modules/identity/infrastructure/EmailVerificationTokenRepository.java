package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.EmailVerificationToken;
import com.flownexus.modules.identity.domain.EmailVerificationTokenStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, UUID> {

    Optional<EmailVerificationToken> findByTokenHash(String tokenHash);

    Optional<EmailVerificationToken> findTopByUserIdOrderByCreatedAtDesc(UUID userId);

    List<EmailVerificationToken> findAllByUserIdAndStatus(UUID userId, EmailVerificationTokenStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE EmailVerificationToken t
            SET t.status = com.flownexus.modules.identity.domain.EmailVerificationTokenStatus.USED,
                t.usedAt = :now
            WHERE t.tokenHash = :tokenHash
              AND t.status = com.flownexus.modules.identity.domain.EmailVerificationTokenStatus.PENDING
              AND t.expiresAt > :now
            """)
    int consumeIfPendingAndValid(@Param("tokenHash") String tokenHash, @Param("now") Instant now);
}
