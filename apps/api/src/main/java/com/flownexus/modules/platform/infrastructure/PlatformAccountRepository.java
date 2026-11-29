package com.flownexus.modules.platform.infrastructure;

import com.flownexus.modules.platform.domain.PlatformAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PlatformAccountRepository extends JpaRepository<PlatformAccount, UUID> {
    Optional<PlatformAccount> findByNormalizedEmail(String normalizedEmail);
}
