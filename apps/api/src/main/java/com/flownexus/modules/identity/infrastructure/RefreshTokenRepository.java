package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHash(String tokenHash);
    List<RefreshToken> findByActorIdAndScopeAndRevokedAtIsNull(UUID actorId, String scope);
    List<RefreshToken> findByFamilyIdAndRevokedAtIsNull(UUID familyId);
}
