package com.flownexus.modules.platform.infrastructure;

import com.flownexus.modules.platform.domain.SupportAccessSession;
import com.flownexus.modules.platform.domain.SupportAccessStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SupportAccessSessionRepository extends JpaRepository<SupportAccessSession, UUID> {

    Optional<SupportAccessSession> findByIdAndTenantId(UUID id, UUID tenantId);

    List<SupportAccessSession> findAllByTenantId(UUID tenantId);

    List<SupportAccessSession> findAllByStatus(SupportAccessStatus status);

    List<SupportAccessSession> findAllByOrderByCreatedAtDesc();
}
